package com.histmersion
package domain.library.acquisition

import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import domain.library.Citekey
import domain.library.sources.SourceService
import kernel.Newtype
import util.jobs.{Job, JobService}
import util.jobs.verified.Stage
import util.nonempty.NonEmptyVector
import util.runtime.{Live, Serial}

import io.github.iltotore.iron.constraint.any.Pure

import java.time.Clock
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
    settings: Live[Recheck.Settings]
) extends SharedCapability:
  private val serial = Serial()
  private val pending = AtomicReference(Option.empty[Rechecking.Pending])

  private def planned(asked: Recheck.Asked)(using Granted.LibraryWrite): Either[Problems, Recheck.Plan] =
    for
      all <- worklist.list(Worklist.Scope.All)
      histories <- attempts.of(all.map(_.id))
      facts <- AcquisitionFacts(sources, worklist, attempts).open()
    yield Recheck.plan(
      facts,
      asked,
      fetching.generation,
      verdicts.current,
      settings.current,
      Recheck.triedToday(histories.values.toVector.flatten, Worklist.Time.of(clock)),
      Worklist.Time.of(clock)
    )

  def run(asked: Recheck.Asked, creator: Creator, detail: Recheck.Count -> Job.Detail)(using
      Granted.LibraryWrite
  ): Either[Problems, Recheck.Report] = serial {
    for
      _ <- Either.cond(pending.get().isEmpty, (), NonEmptyVector.one(Rechecking.Problem.Busy))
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
              pending.set(Some(Rechecking.Pending(job, asked, creator)))
              Rechecking.empty(asked, plan, Vector.empty, Some(job))
            }
        else perform(asked, plan, creator, None)
    yield report
  }

  def drain()(using Granted.LibraryWrite): Either[Problems, Unit] = serial {
    pending.getAndSet(None) match
      case None       => Right(())
      case Some(work) =>
        for
          _ <- jobs.transition(work.job.id, expected = Stage.Queued, to = Stage.Running)
          _ <- planned(work.asked).flatMap(plan =>
            perform(work.asked, plan, work.creator, Some(Rechecking.Note.job(work.job.id)))
          ) match
            case Right(result)  => jobs.done(work.job.id, Rechecking.Progress.of(result))
            case Left(problems) =>
              jobs.failed(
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
        yield ()
  }

  def recover(): Either[Problems, Job.Count] = jobs.interrupted(Job.Kind("acquire_recheck"))

  private def perform(asked: Recheck.Asked, plan: Recheck.Plan, creator: Creator, job: Option[Worklist.Job])(using
      Granted.LibraryWrite
  ): Either[Problems, Recheck.Report] =
    val facts = plan.closing ++ plan.trying
    facts
      .foldLeft[Either[Problems, Vector[(Recheck.Result, Recheck.Row)]]](Right(Vector.empty)) { (before, fact) =>
        for
          rows <- before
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
          case _                                => Vector.empty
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
              case Attempt.Outcome.Closed(_) | Attempt.Outcome.Legacy(_, _) =>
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
  final private case class Pending(job: Job, asked: Recheck.Asked, creator: Creator)
  enum Problem extends KernelProblem derives CanEqual:
    case Busy
    def outcome: Outcome = Outcome.Conflict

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
        case Attempt.Outcome.Closed(_) | Attempt.Outcome.Legacy(_, _) => "in the corpus")
      Recheck.Row.Detail.lift.carried(text)

  private object Progress extends Newtype[String, Pure]:
    def of(report: Recheck.Report): Job.Progress =
      val text: T = carry(
        s"${report.plan.trying.size}/${report.plan.trying.size} items · ${report.closed} closed · ${report.fetched} fetched · ${report.noCopy} no legal copy · ${report.failed} failed"
      )
      Job.Progress.lift.carried(text)
