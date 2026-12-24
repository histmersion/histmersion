package com.histmersion
package domain.library.acquisition

import domain.automation.subjects.{Autopilot, SubjectService}
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import domain.library.Citekey
import domain.library.sources.SourceService
import kernel.Newtype
import util.database.Writes
import util.jobs.{Job, JobService}
import util.jobs.verified.Stage
import util.nonempty.NonEmptyVector
import util.runtime.{Live, Serial}

import io.github.iltotore.iron.constraint.any.Pure

import java.time.{Clock, Duration}
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference

import scala.caps.SharedCapability

final class Rechecking(
    sources: SourceService,
    worklist: WorklistService,
    attempts: AttemptService,
    fetching: Fetching,
    acquiring: Acquiring,
    jobs: JobService,
    clock: Clock,
    verdicts: Live[Verdict.Settings],
    settings: Live[Recheck.Settings],
    schedule: Live[Recheck.Schedule],
    subjects: SubjectService
) extends SharedCapability:
  private val serial = Serial()
  private val pending = AtomicReference(Option.empty[Rechecking.Pending])
  private val lastPass = AtomicReference(Option.empty[Worklist.Time])
  private val paused = AtomicReference(Option.empty[Rechecking.Pending])
  private val requested = ConcurrentHashMap[Id[Job], Job.Stop]()

  def restored()(using quiet: Writes.Quiet): Either[Problems, Unit] = quiet {
    serial {
      pending.set(None)
      paused.set(None)
      requested.clear()
      lastPass.set(None)
    }
  }

  def control: Job.Control = RecheckControl()

  def running: Option[Job] = pending.get().map(_.job)

  final private class RecheckControl extends Job.Control:
    def definition: Job.Kinds.Entry = Rechecking.entry

    def control(job: Job, action: Job.Control.Action): Either[Problems, Job] =
      jobs.find(job.id).flatMap { fresh =>
        def refused(reason: Job.Control.Refusal): Either[Problems, Job] =
          Left(NonEmptyVector.one(Job.Control.Problem.Refused(fresh.id, action, reason)))
        if fresh.kind != definition.kind then refused(Job.Control.Refusal.NotStoppable)
        else if Stage.isTerminal(fresh.stage) then refused(Job.Control.Refusal.Ended)
        else
          (action, fresh.stage) match
            case (Job.Control.Action.Pause, Stage.Running) =>
              if Option(requested.get(fresh.id)).contains(Job.Stop.Cancel) then refused(Job.Control.Refusal.Stopping)
              else
                val _ = requested.put(fresh.id, Job.Stop.Pause)
                Right(fresh)
            case (Job.Control.Action.Pause, Stage.Paused)  => refused(Job.Control.Refusal.AlreadyPaused)
            case (Job.Control.Action.Pause, _)             => refused(Job.Control.Refusal.NotStarted)
            case (Job.Control.Action.Resume, Stage.Paused) =>
              serial {
                paused.get().filter(_.job.id == fresh.id) match
                  case None                              => refused(Job.Control.Refusal.PausedBeforeRestart)
                  case Some(_) if pending.get().nonEmpty => refused(Job.Control.Refusal.Busy)
                  case Some(work)                        =>
                    jobs.transition(job = fresh.id, expected = Stage.Paused, to = Stage.Running).map { running =>
                      paused.set(None)
                      pending.set(Some(work))
                      running
                    }
              }
            case (Job.Control.Action.Resume, _)             => refused(Job.Control.Refusal.NotPaused)
            case (Job.Control.Action.Cancel, Stage.Running) =>
              val _ = requested.put(fresh.id, Job.Stop.Cancel)
              Right(fresh)
            case (Job.Control.Action.Cancel, stage) =>
              serial {
                jobs.stop(job = fresh.id, expected = stage, stop = Job.Stop.Cancel).map { cancelled =>
                  if pending.get().exists(_.job.id == fresh.id) then pending.set(None)
                  if paused.get().exists(_.job.id == fresh.id) then paused.set(None)
                  cancelled
                }
              }
      }

  def inspect()(using Granted.LibraryRead): Either[Problems, Recheck.Inspection] =
    val now = Worklist.Time.of(clock)
    for
      items <- worklist.list(Worklist.Scope.All)
      histories <- attempts.of(items.map(_.id))
      facts <- AcquisitionFacts(sources, worklist, attempts).open()
      automation <- subjects.allowance(Autopilot.Time.lift.carried(now))
    yield
      val history = histories.values.toVector.flatten
      val tried = Recheck.triedToday(history, now)
      val fetched = Recheck.fetchedToday(history, now)
      val shared = Recheck.shared(automation, schedule.current, fetched)
      val cap = shared.fold(settings.current.perPass)(room =>
        Recheck.Count.shared(
          own = settings.current.perPass,
          left = room.left,
          cap = room.cap,
          backlog = room.backlog,
          fetched = room.fetched,
          percent = schedule.current.share
        )
      )
      val plan = Recheck.plan(
        facts,
        Recheck.Asked(Recheck.Mode.DryRun, Recheck.Scope.Due, None, None),
        fetching.generation,
        verdicts.current,
        Recheck.Settings(perPass = cap, perDay = settings.current.perDay, kept = settings.current.kept),
        tried,
        now
      )
      val week =
        history.filter(a => Worklist.Time.due(at = Worklist.Time.plus(now, Duration.ofDays(-7L)), now = a.attemptedAt))
      val next = if plan.due == Recheck.Count(0) then
        facts
          .flatMap(_.attempts.headOption)
          .filter(_.generation == fetching.generation)
          .map(a =>
            Worklist.Time.plus(a.attemptedAt, if a.failed then verdicts.current.retry else verdicts.current.every)
          )
          .minOption
      else lastPass.get().map(Worklist.Time.plus(_, schedule.current.every))
      Recheck.Inspection(
        plan,
        triedToday = tried,
        fetchedToday = fetched,
        closedWeek = Recheck.Count.of(week.filter(_.outcome match
          case Attempt.Outcome.Closed(_) => true
          case Attempt.Outcome.Fetched(_) | Attempt.Outcome.NoCopy | Attempt.Outcome.Failed(_) |
              Attempt.Outcome.Legacy(_, _) | Attempt.Outcome.Unreadable(_, _, _) =>
            false)),
        fetchedWeek = Recheck.Count.of(week.filter(_.outcome match
          case Attempt.Outcome.Fetched(_) => true
          case Attempt.Outcome.Closed(_) | Attempt.Outcome.NoCopy | Attempt.Outcome.Failed(_) |
              Attempt.Outcome.Legacy(_, _) | Attempt.Outcome.Unreadable(_, _, _) =>
            false)),
        next = next,
        draining = automation.switch.draining,
        job = pending.get().map(_.job)
      )

  private def planned(asked: Recheck.Asked)(using Granted.LibraryWrite): Either[Problems, Recheck.Plan] =
    for
      all <- worklist.list(Worklist.Scope.All)
      histories <- attempts.of(all.map(_.id))
      facts <- AcquisitionFacts(sources, worklist, attempts).open()
      automation <- subjects.allowance(Autopilot.Time.lift.carried(Worklist.Time.of(clock)))
    yield
      val shared = Recheck.shared(
        automation,
        schedule.current,
        Recheck.fetchedToday(histories.values.toVector.flatten, Worklist.Time.of(clock))
      )
      val capped = shared.fold(asked.limit.getOrElse(settings.current.perPass))(room =>
        Recheck.Count.shared(
          own = asked.limit.getOrElse(settings.current.perPass),
          left = room.left,
          cap = room.cap,
          backlog = room.backlog,
          fetched = room.fetched,
          percent = schedule.current.share
        )
      )
      Recheck.plan(
        facts,
        Recheck.Asked(asked.mode, asked.scope, asked.item, Some(capped)),
        fetching.generation,
        verdicts.current,
        Recheck.Settings(perPass = capped, perDay = settings.current.perDay, kept = settings.current.kept),
        Recheck.triedToday(histories.values.toVector.flatten, Worklist.Time.of(clock)),
        Worklist.Time.of(clock)
      )

  def tick()(using Granted.LibraryWrite): Either[Problems, Unit] = serial {
    val now = Worklist.Time.of(clock)
    val current = schedule.current
    for
      automation <- subjects.allowance(Autopilot.Time.lift.carried(now))
      _ <-
        if automation.switch.draining == Autopilot.Draining(literal = true) then Right(())
        else if pending.get().isDefined then drain()
        else if current.enabled == Autopilot.Enabled(literal = true) && current.managers == Autopilot
            .Enabled(literal = true) &&
          lastPass.get().forall(last => Worklist.Time.due(at = Worklist.Time.plus(last, current.every), now = now))
        then
          lastPass.set(Some(now))
          val asked = Recheck.Asked(Recheck.Mode.Apply, Recheck.Scope.Due, None, None)
          planned(asked).flatMap(plan => perform(asked, plan, Rechecking.creator, None)).map(_ => ())
        else Right(())
    yield ()
  }

  def run(asked: Recheck.Asked, creator: Creator, detail: Recheck.Count -> Job.Detail)(using
      Granted.LibraryWrite
  ): Either[Problems, Recheck.Report] = serial {
    for
      _ <- Either.cond(
        asked.mode == Recheck.Mode.DryRun || pending.get().isEmpty,
        (),
        NonEmptyVector.one(Rechecking.Problem.Busy)
      )
      automation <- subjects.allowance(Autopilot.Time.lift.carried(Worklist.Time.of(clock)))
      _ <- Either.cond(
        asked.mode == Recheck.Mode.DryRun || automation.switch.draining == Autopilot.Draining(literal = false),
        (),
        NonEmptyVector.one(Rechecking.Problem.Draining)
      )
      plan <- planned(asked)
      report <-
        if asked.mode == Recheck.Mode.DryRun then
          Right(
            Rechecking.empty(asked, plan, (plan.closing ++ plan.trying ++ plan.unidentified).map(Recheck.preview), None)
          )
        else if asked.item.isEmpty && (asked.scope == Recheck.Scope.All || Recheck.Count.many(
            Recheck.Count.of(plan.trying)
          ))
        then
          jobs
            .create(
              Job.Kind("acquire_recheck"),
              creator,
              Some(detail(if asked.scope == Recheck.Scope.All then Recheck.Count(0) else plan.allowance))
            )
            .map { job =>
              pending.set(
                Some(
                  Rechecking.Pending(
                    job,
                    asked,
                    creator,
                    Recheck.Checkpoint(asked.scope, plan.allowance, Worklist.Time.of(clock))
                  )
                )
              )
              Rechecking.empty(asked, plan, Vector.empty, Some(job))
            }
        else perform(asked, plan, creator, None)
    yield report
  }

  def drain()(using Granted.LibraryWrite): Either[Problems, Unit] = serial {
    pending.get() match
      case None       => Right(())
      case Some(work) =>
        for
          current <- jobs.find(work.job.id)
          _ <-
            if Stage.same(one = current.stage, other = Stage.Queued) then
              jobs.transition(work.job.id, expected = Stage.Queued, to = Stage.Running).map(_ => ())
            else Right(())
          _ <- resumed(work).flatMap(resume =>
            perform(work.asked, resume.plan, work.creator, Some(Rechecking.Note.job(work.job.id)), Some(work.job.id))
              .map(report => Rechecking.Completed(report, resume.before))
          ) match
            case Right(completed) =>
              val _ = requested.remove(work.job.id)
              jobs
                .done(work.job.id, Rechecking.Progress.of(completed.report, completed.before))
                .map(_ => pending.set(None))
            case Left(problems) if Rechecking.drained(problems) => Right(())
            case Left(Rechecking.Halted(stop))                  =>
              val _ = requested.remove(work.job.id)
              jobs.stop(job = work.job.id, expected = Stage.Running, stop = stop).map { _ =>
                pending.set(None)
                if stop == Job.Stop.Pause then paused.set(Some(work))
              }
            case Left(problems) =>
              jobs
                .failed(
                  work.job.id,
                  Job.Progress("acquisition recheck failed"),
                  problems.map(problem =>
                    Job.Entry(
                      Job.Entry.Group("acquisition"),
                      Job.Entry.Case("RecheckFailed"),
                      Job.Entry.Text.lift.carried(Rechecking.Note.error(problem))
                    )
                  )
                )
                .map(_ => pending.set(None))
        yield ()
  }

  private def resumed(
      work: Rechecking.Pending
  )(using Granted.LibraryWrite): Either[Problems, Rechecking.Resume] =
    for
      all <- worklist.list(Worklist.Scope.All)
      histories <- attempts.of(all.map(_.id))
      facts <- AcquisitionFacts(sources, worklist, attempts).open()
    yield
      val since = histories.values.toVector.flatten.filter(a =>
        Worklist.Time.due(at = work.checkpoint.since, now = a.attemptedAt)
      )
      val settingsNow = settings.current
      val left =
        Recheck.Count.remaining(cap = work.checkpoint.upTo, spent = Recheck.triedToday(since, work.checkpoint.since))
      Rechecking.Resume(
        Recheck.plan(
          Recheck.remaining(facts, work.checkpoint),
          Recheck.Asked(work.asked.mode, work.asked.scope, None, Some(left)),
          fetching.generation,
          verdicts.current,
          Recheck.Settings(perPass = left, perDay = left, kept = settingsNow.kept),
          Recheck.Count(0),
          Worklist.Time.of(clock)
        ),
        since
      )

  def recover(read: Job.Detail -> Either[Problems, Recheck.Checkpoint]): Either[Problems, Job.Count] = serial {
    for
      unfinished <- jobs.pending(Job.Kind("acquire_recheck"))
      _ <- Either.cond(unfinished.size <= 1, (), NonEmptyVector.one(Rechecking.Problem.Busy))
      restored <- unfinished.headOption.fold[Either[Problems, Option[Rechecking.Pending]]](Right(None)) { job =>
        job.detail.toRight(NonEmptyVector.one(Rechecking.Problem.Unreadable)).flatMap(read).map { checkpoint =>
          Some(
            Rechecking
              .Pending(job, Recheck.Asked(Recheck.Mode.Apply, checkpoint.scope, None, None), job.creator, checkpoint)
          )
        }
      }
    yield
      pending.set(restored)
      if restored.isDefined then Job.Count(1) else Job.Count(0)
  }

  private def perform(
      asked: Recheck.Asked,
      plan: Recheck.Plan,
      creator: Creator,
      job: Option[Worklist.Job],
      steered: Option[Id[Job]] = None
  )(using
      Granted.LibraryWrite
  ): Either[Problems, Recheck.Report] =
    val facts = plan.closing ++ plan.trying
    facts
      .foldLeft[Either[Problems, Vector[(Recheck.Result, Recheck.Row)]]](Right(Vector.empty)) { (before, fact) =>
        for
          rows <- before
          _ <- steered
            .flatMap(id => Option(requested.get(id)))
            .map(stop => NonEmptyVector.one(Rechecking.Problem.Stopped(stop)))
            .toLeft(())
          automation <- subjects.allowance(Autopilot.Time.lift.carried(Worklist.Time.of(clock)))
          _ <- Either.cond(
            automation.switch.draining == Autopilot.Draining(literal = false),
            (),
            NonEmptyVector.one(Rechecking.Problem.Draining)
          )
          row <- checked(fact, creator, job)
        yield rows :+ row
      }
      .map { rows =>
        def count(result: Recheck.Result): Recheck.Count = Recheck.Count.of(rows.filter(_._1 == result))
        Recheck.Report(
          asked.mode,
          plan,
          closed = count(Recheck.Result.Closed),
          fetched = count(Recheck.Result.Fetched),
          noCopy = count(Recheck.Result.NoCopy),
          failed = count(Recheck.Result.Failed),
          rows.map(_._2) ++ plan.unidentified.map(Recheck.preview),
          None
        )
      }

  private def checked(fact: Recheck.Fact, creator: Creator, job: Option[Worklist.Job])(using
      Granted.LibraryWrite
  ): Either[Problems, (Recheck.Result, Recheck.Row)] =
    val generation = fetching.generation
    val now = Worklist.Time.of(clock)
    fact.action match
      case Recheck.Action.NoDoi               => Right(Recheck.Result.NoCopy -> Recheck.preview(fact))
      case Recheck.Action.Close(doi, citekey) =>
        for
          _ <- worklist.edit(
            fact.item.id,
            Worklist.Edit(
              Some(Worklist.Status.Done),
              None,
              None,
              Some(Rechecking.Note.fulfilled(citekey)),
              None,
              job,
              None
            )
          )
          _ <- attempts.record(
            fact.item.id,
            Attempt(
              now,
              Attempt.Trigger.Recheck,
              generation,
              Attempt.Outcome.Closed(Attempt.Citekey.lift.carried(citekey)),
              Vector.empty,
              None
            ),
            settings.current.kept
          )
        yield Recheck.Result.Closed -> Recheck.Row(
          fact.item.id,
          Some(doi),
          Recheck.Row.Action("closed"),
          Recheck.Row.Detail("in the corpus with its original"),
          Some(citekey)
        )
      case Recheck.Action.Fetch(doi, into) =>
        val result = acquiring.recheck(
          Acquiring.Asked(
            Work.Written.lift.carried(doi),
            into,
            None,
            Acquiring.Refetch.Reuse,
            Acquiring.Chain.LegalOnly,
            Acquiring.Caller.Agent
          ),
          creator,
          fact.item.id
        )
        val outcome = result match
          case Right(report) =>
            report.file.fold[Attempt.Outcome](Attempt.Outcome.NoCopy)(file =>
              Attempt.Outcome.Fetched(Attempt.Provider.lift.carried(file.source))
            )
          case Left(problems) => Attempt.Outcome.Failed(problems.map(Rechecking.issue))
        val answers = result.toOption.toVector.flatMap(_.steps).flatMap {
          case Acquiring.Step.Answered(answers) => answers.flatMap(BrowserAcquiring.answer)
          case Acquiring.Step.Metadata(_, _, _) | Acquiring.Step.LegalOnly | Acquiring.Step.Fetched(_, _) |
              Acquiring.Step.Skipped(_, _) | Acquiring.Step.Missed(_) | Acquiring.Step.References(_, _) |
              Acquiring.Step.Stored(_, _) | Acquiring.Step.Licensed(_) | Acquiring.Step.Acquire(_) |
              Acquiring.Step.Assessed(_, _) =>
            Vector.empty
        }
        val oa = result.toOption.toVector.flatMap(_.steps).collectFirst {
          case Acquiring.Step.Metadata(Some(work), _, _) if work.access == Work.Access.Open =>
            Attempt.Oa(
              work.oaStatus.map(Attempt.Status.lift.carried(_)),
              work.oaUrl.map(Attempt.Url.lift.carried(_)),
              work.licence.map(Attempt.Licence.lift.carried(_)),
              Attempt.Scripts.Allowed
            )
        }
        attempts
          .record(
            fact.item.id,
            Attempt(now, Attempt.Trigger.Recheck, generation, outcome, answers, oa),
            settings.current.kept
          )
          .map { _ =>
            val (action, state) = outcome match
              case Attempt.Outcome.Fetched(_) => (Recheck.Row.Action("fetched"), Recheck.Result.Fetched)
              case Attempt.Outcome.NoCopy     => (Recheck.Row.Action("no-copy"), Recheck.Result.NoCopy)
              case Attempt.Outcome.Failed(_)  => (Recheck.Row.Action("failed"), Recheck.Result.Failed)
              case Attempt.Outcome.Closed(_) | Attempt.Outcome.Legacy(_, _) | Attempt.Outcome.Unreadable(_, _, _) =>
                (Recheck.Row.Action("failed"), Recheck.Result.Failed)
            state -> Recheck.Row(
              fact.item.id,
              Some(doi),
              action,
              Rechecking.Note.detail(outcome),
              result.toOption.map(_.citekey).orElse(into)
            )
          }

object Rechecking:
  final private case class Resume(plan: Recheck.Plan, before: Vector[Attempt])
  final private case class Completed(report: Recheck.Report, before: Vector[Attempt])
  private def drained(problems: Problems): Boolean = problems.toVector match
    case Vector(Problem.Draining) => true
    case _                        => false
  private object Halted:
    def unapply(problems: Problems): Option[Job.Stop] = problems.toVector match
      case Vector(Problem.Stopped(stop)) => Some(stop)
      case _                             => None
  def entry: Job.Kinds.Entry =
    Job.Kinds.Entry(Job.Kind("acquire_recheck"), Job.Kinds.Name("Check what to acquire again"), Job.Kinds.Stoppable.Yes)
  private def creator: Creator = Creator.Automated(
    Creator.Part.Unrecorded,
    Creator.Part.Known(Creator.Workflow("acquire-recheck")),
    Creator.Part.Known(Creator.Agent.Code),
    Creator.Part.Known(Creator.Surface.Internal)
  )
  final private case class Pending(job: Job, asked: Recheck.Asked, creator: Creator, checkpoint: Recheck.Checkpoint)
  enum Problem extends KernelProblem derives CanEqual:
    case Busy
    case Unreadable
    case Draining
    case Stopped(stop: Job.Stop)
    def outcome: Outcome = this match
      case Busy | Draining | Stopped(_) => Outcome.Conflict
      case Unreadable                   => Outcome.Unavailable

  private def empty(
      asked: Recheck.Asked,
      plan: Recheck.Plan,
      rows: Vector[Recheck.Row],
      job: Option[Job]
  ): Recheck.Report =
    Recheck.Report(
      asked.mode,
      plan,
      closed = Recheck.Count(0),
      fetched = Recheck.Count(0),
      noCopy = Recheck.Count(0),
      failed = Recheck.Count(0),
      rows,
      job
    )

  private def issue(problem: KernelProblem): AcquisitionIssue =
    AcquisitionIssue(
      AcquisitionIssue.Group("recheck"),
      AcquisitionIssue.Kind("Failed"),
      AcquisitionIssue.Text.decoded(problem.toString),
      AcquisitionIssue.Value.Empty
    )

  private object Note extends Newtype[String, Pure]:
    def job(id: Id[Job]): Worklist.Job =
      val text: T = carry(id.toString)
      Worklist.Job.lift.carried(text)
    def error(problem: KernelProblem): T = carry(problem.toString)
    def fulfilled(citekey: Citekey): Worklist.Reason =
      val text: T = carry(s"ingested as [[$citekey]]")
      Worklist.Reason.lift.carried(text)
    def detail(outcome: Attempt.Outcome): Recheck.Row.Detail =
      val text: T = carry(outcome match
        case Attempt.Outcome.Fetched(source) =>
          s"a legal copy found ($source) — converting; the item closes once it is stored"
        case Attempt.Outcome.NoCopy      => "no legal copy"
        case Attempt.Outcome.Failed(why) => why.toVector.map(_.text.toString).mkString("; ")
        case Attempt.Outcome.Closed(_) | Attempt.Outcome.Legacy(_, _) => "in the corpus"
        case Attempt.Outcome.Unreadable(trigger, outcome, why)        =>
          s"unreadable: trigger '$trigger', outcome '$outcome' (${why.toVector.map(_.text.toString).mkString("; ")})")
      Recheck.Row.Detail.lift.carried(text)

  private object Progress extends Newtype[String, Pure]:
    def of(report: Recheck.Report, before: Vector[Attempt]): Job.Progress =
      val priorTries = Recheck.Count.of(before.filter(_.outcome match
        case Attempt.Outcome.Fetched(_) | Attempt.Outcome.NoCopy | Attempt.Outcome.Failed(_) |
            Attempt.Outcome.Unreadable(_, _, _) =>
          true
        case Attempt.Outcome.Closed(_) | Attempt.Outcome.Legacy(_, _) => false))
      val tried = Recheck.Count.sum(Vector(Recheck.Count.of(report.plan.trying), priorTries))
      val closed = Recheck.Count.sum(
        Vector(
          report.closed,
          Recheck.Count.of(before.filter(_.outcome match
            case Attempt.Outcome.Closed(_) => true
            case Attempt.Outcome.Fetched(_) | Attempt.Outcome.NoCopy | Attempt.Outcome.Failed(_) |
                Attempt.Outcome.Legacy(_, _) | Attempt.Outcome.Unreadable(_, _, _) =>
              false))
        )
      )
      val fetched = Recheck.Count.sum(
        Vector(
          report.fetched,
          Recheck.Count.of(before.filter(_.outcome match
            case Attempt.Outcome.Fetched(_) => true
            case Attempt.Outcome.Closed(_) | Attempt.Outcome.NoCopy | Attempt.Outcome.Failed(_) |
                Attempt.Outcome.Legacy(_, _) | Attempt.Outcome.Unreadable(_, _, _) =>
              false))
        )
      )
      val noCopy =
        Recheck.Count.sum(Vector(report.noCopy, Recheck.Count.of(before.filter(_.outcome == Attempt.Outcome.NoCopy))))
      val failed = Recheck.Count.sum(
        Vector(
          report.failed,
          Recheck.Count.of(before.filter(_.outcome match
            case Attempt.Outcome.Failed(_) => true
            case Attempt.Outcome.Closed(_) | Attempt.Outcome.Fetched(_) | Attempt.Outcome.NoCopy |
                Attempt.Outcome.Legacy(_, _) | Attempt.Outcome.Unreadable(_, _, _) =>
              false))
        )
      )
      val text: T = carry(
        s"${tried.toString}/${tried.toString} items · ${closed.toString} closed · ${fetched.toString} fetched · ${noCopy.toString} no legal copy · ${failed.toString} failed"
      )
      Job.Progress.lift.carried(text)
