package com.histmersion
package domain.catalogue.events

import api.jobs.{EventImportReport, EventRederiveReport, JobDetail}
import domain.catalogue.evidence.EventLinkService
import domain.catalogue.gazetteer.RawText
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.problem.{Problem as KernelProblem, Problems}
import kernel.Newtype
import kernel.boundary.text.Show.shown
import operations.registry.Answers
import util.jobs.{Job, JobService}
import util.jobs.verified.Stage
import util.nonempty.NonEmptyVector

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import java.util.concurrent.{ConcurrentHashMap, ConcurrentLinkedQueue}
import java.util.concurrent.locks.ReentrantLock

import scala.annotation.tailrec
import scala.caps.SharedCapability

final class EventsJobRunner(jobs: JobService, work: EventJobs^, answers: Answers) extends SharedCapability:
  import EventsJobRunner.*

  private val pending = new ConcurrentLinkedQueue[Pending]()
  private val asked = new ConcurrentHashMap[Id[Job], Asked]()
  private val requested = new ConcurrentHashMap[Id[Job], Job.Stop]()
  private val lifecycle = ReentrantLock()

  private def locked[A](body: => A): A =
    lifecycle.lock()
    try body
    finally lifecycle.unlock()

  def controls: Vector[Job.Control] =
    Vector(
      Controlled(EventsJobKinds.EventsImport),
      Controlled(EventsJobKinds.EventsRederive),
      Controlled(EventsJobKinds.EventsCandidates)
    )

  def start(request: Asked)(using creator: Creator): Either[Problems, Job] =
    locked {
      jobs
        .create(kind = request.entry.kind, creator = creator, detail = Some(written(detailOf(request.subject))))
        .map { job =>
          val _ = asked.put(job.id, request)
          val _ = pending.add(Pending(job.id, Start.Fresh))
          job
        }
    }

  def drain()(using Granted.CatalogueRead, Granted.CatalogueWrite): Either[Problems, Unit] =
    @tailrec
    def loop(failed: Vector[KernelProblem]): Vector[KernelProblem] =
      Option(pending.poll()) match
        case None       => failed
        case Some(item) =>
          run(item) match
            case Left(problems) => loop(failed ++ problems.toVector)
            case Right(())      => loop(failed)
    NonEmptyVector.from(loop(Vector.empty)).toLeft(())

  final private class Controlled(entry: Job.Kinds.Entry) extends Job.Control:
    def definition: Job.Kinds.Entry = entry

    def control(job: Job, action: Job.Control.Action): Either[Problems, Job] =
      locked {
        jobs.find(job.id).flatMap { fresh =>
          def refused(reason: Job.Control.Refusal): Either[Problems, Job] =
            Left(NonEmptyVector.one(Job.Control.Problem.Refused(fresh.id, action, reason)))
          if fresh.kind != entry.kind || entry.stoppable == Job.Kinds.Stoppable.No then
            refused(Job.Control.Refusal.NotStoppable)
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
                if !asked.containsKey(fresh.id) then refused(Job.Control.Refusal.PausedBeforeRestart)
                else
                  jobs.transition(job = fresh.id, expected = Stage.Paused, to = Stage.Running).map { running =>
                    val _ = requested.remove(fresh.id)
                    val _ = pending.add(Pending(fresh.id, Start.Resumed))
                    running
                  }
              case (Job.Control.Action.Resume, _)             => refused(Job.Control.Refusal.NotPaused)
              case (Job.Control.Action.Cancel, Stage.Running) =>
                val _ = requested.put(fresh.id, Job.Stop.Cancel)
                Right(fresh)
              case (Job.Control.Action.Cancel, stage) =>
                jobs.stop(job = fresh.id, expected = stage, stop = Job.Stop.Cancel).map { cancelled =>
                  val _ = pending.removeIf(item => item.job == fresh.id)
                  forget(fresh.id)
                  cancelled
                }
        }
      }

  final private class Steered(job: Id[Job]) extends EventJobs.Control:
    def stop: Option[EventJobs.Stop] =
      Option(requested.get(job)).map {
        case Job.Stop.Pause  => EventJobs.Stop.Pause
        case Job.Stop.Cancel => EventJobs.Stop.Cancel
      }

    def progress(note: EventJobs.Progress): Unit =
      val _ = jobs.progress(job = job, note = noteOf(progressText(note)))
      ()

  private def claimed(item: Pending): Either[Problems, Option[(Job, Asked)]] =
    locked {
      Option(asked.get(item.job)) match
        case None          => Right(None)
        case Some(request) =>
          val started = item.start match
            case Start.Fresh   => jobs.transition(job = item.job, expected = Stage.Queued, to = Stage.Running)
            case Start.Resumed => jobs.find(item.job)
          started match
            case Right(job) if Stage.same(one = job.stage, other = Stage.Running) => Right(Some((job, request)))
            case Right(_)                                                         => Right(None)
            case Left(problems) if gone(problems)                                 => Right(None)
            case Left(problems)                                                   => Left(problems)
    }

  private def run(item: Pending)(using Granted.CatalogueRead, Granted.CatalogueWrite): Either[Problems, Unit] =
    claimed(item).flatMap {
      case None                 => Right(())
      case Some((job, request)) =>
        given Creator = job.creator
        val steered = Steered(job.id)
        val outcome: Either[Problems, EventJobs.Outcome[Finished]] = request match
          case Asked.Import(importing, _) =>
            work.run(importing, steered).map(_.map(report => Finished.imported(report, answers)))
          case Asked.Rederive(rederiving) =>
            work.rederive(rederiving, steered).map(report => EventJobs.Outcome.Finished(Finished.rederived(report)))
          case Asked.Candidates(checking) =>
            work.candidates(checking, steered).map(_.map(Finished.checked))
        concluded(job, request, outcome)
    }

  private def concluded(
      job: Job,
      request: Asked,
      outcome: Either[Problems, EventJobs.Outcome[Finished]]
  ): Either[Problems, Unit] =
    locked {
      val recorded: Either[Problems, Job] = outcome match
        case Left(problems) =>
          forget(job.id)
          jobs.failed(job = job.id, summary = noteOf("the job failed"), problems = entriesOf(problems, answers))
        case Right(EventJobs.Outcome.Finished(finished)) =>
          forget(job.id)
          for
            _ <- jobs.detail(job = job.id, detail = written(detailed(request, finished)))
            done <- jobs.done(job = job.id, summary = finished.summary)
          yield done
        case Right(EventJobs.Outcome.Stopped(stop, finished)) =>
          val halt = stop match
            case EventJobs.Stop.Pause  => Job.Stop.Pause
            case EventJobs.Stop.Cancel => Job.Stop.Cancel
          if halt == Job.Stop.Cancel then forget(job.id)
          else
            val _ = requested.remove(job.id)
          for
            _ <- jobs.detail(job = job.id, detail = written(detailed(request, finished)))
            stopped <- jobs.stop(job = job.id, expected = Stage.Running, stop = halt)
          yield stopped
      recorded.map(_ => ())
    }

  private def forget(id: Id[Job]): Unit =
    val _ = asked.remove(id)
    val _ = requested.remove(id)
    ()

object EventsJobRunner:
  enum Start derives CanEqual:
    case Fresh, Resumed

  final private case class Pending(job: Id[Job], start: Start)

  type Subject = Subject.T
  object Subject extends Newtype[String, Pure]:
    private[events] def lifted(raw: String): Subject = carry(raw)
    private[events] def rawOf(value: Subject): String = unwrap(value)

  enum Asked:
    case Import(request: EventJobs.Request, title: Event.CatalogueInfo.Title)
    case Rederive(request: EventJobs.RederiveRequest)
    case Candidates(request: EventJobs.CandidatesRequest)

    def entry: Job.Kinds.Entry = this match
      case Import(_, _)  => EventsJobKinds.EventsImport
      case Rederive(_)   => EventsJobKinds.EventsRederive
      case Candidates(_) => EventsJobKinds.EventsCandidates

    def subject: Subject = this match
      case Import(request, title) =>
        Subject.lifted(
          s"${title.shown} events${if request.dryRun == EventJobs.DryRun.DryRun then " (dry run)" else ""}"
        )
      case Rederive(request) =>
        Subject.lifted(request.provider.fold("every catalogue's events")(found => Event.Catalogue.rawOf(found)))
      case Candidates(request) =>
        request.event match
          case Some(id) => Subject.lifted(s"candidates of ${Event.Id.rawOf(id)}")
          case None     =>
            request.selection match
              case EventLinkService.Selection.All => Subject.lifted("candidate links of every event")
              case EventLinkService.Selection.Due => Subject.lifted("candidate links of the events not checked yet")

  final private case class Finished(
      summary: Job.Progress,
      eventImport: Option[EventImportReport],
      eventRederive: Option[EventRederiveReport]
  )

  private object Finished:
    def imported(report: EventJobs.Report, answers: Answers): Finished =
      Finished(
        summary = noteOf(EventsControllers.importSummary(report, answers)),
        eventImport = Some(EventsControllers.wireImportReport(report, answers)),
        eventRederive = None
      )

    def rederived(report: EventJobs.RederiveReport): Finished =
      Finished(
        summary = noteOf(EventsControllers.rederiveSummary(report)),
        eventImport = None,
        eventRederive = Some(EventsControllers.wireRederiveReport(report))
      )

    def checked(report: EventJobs.CandidatesReport): Finished =
      Finished(
        summary = noteOf(s"${count(report.events)} event(s) checked · ${count(report.candidates)} candidate(s)"),
        eventImport = None,
        eventRederive = None
      )

  private def gone(problems: Problems): Boolean =
    problems.toVector.forall {
      case Job.Problem.Moved(_) | Job.Problem.Missing(_) => true
      case _                                             => false
    }

  private def detailCodec: KindlingsJsonValueCodec[JobDetail] = summon[KindlingsJsonValueCodec[JobDetail]]

  private def written(detail: JobDetail): Job.Detail =
    Job.Detail.lift.carried(RawText.lifted(writeToString(detail)(using detailCodec)))

  private def detailOf(subject: Subject): JobDetail =
    JobDetail(
      about = None,
      basemap = None,
      eventImport = None,
      eventRederive = None,
      events = Some(JobDetail.Raw.lift.carried(RawText.lifted(Subject.rawOf(subject)))),
      init = None,
      mergeApply = None,
      media = None,
      planHash = None,
      recheck = None,
      skippedPeriodCount = JobDetail.SkippedCount.lift.carried(EventImportService.Count.counted(0)),
      skippedPeriods = Vector.empty,
      vacuum = None
    )

  private def detailed(request: Asked, finished: Finished): JobDetail =
    detailOf(request.subject)
      .modify(_.eventImport)
      .setTo(finished.eventImport)
      .modify(_.eventRederive)
      .setTo(finished.eventRederive)

  private def noteOf(text: String): Job.Progress = Job.Progress.lift.carried(RawText.lifted(text))

  private def count(value: EventImportService.Count): String = EventImportService.Count.rawOf(value).toString

  private def progressText(note: EventJobs.Progress): String = note match
    case EventJobs.Progress.Imported(report) =>
      s"${count(report.parts)} part(s) · ${count(report.records)} read · ${count(report.kept)} kept · " +
        s"${count(report.created)} new · ${count(report.matched)} matched"
    case EventJobs.Progress.Rederived(done, total) => s"${count(done)} of ${count(total)} record(s) re-derived"
    case EventJobs.Progress.Checked(report, total) =>
      s"${count(report.events)} of ${count(total)} event(s) checked · ${count(report.candidates)} candidate(s)"

  private def entriesOf(problems: Problems, answers: Answers): NonEmptyVector[Job.Entry] =
    problems.map { problem =>
      val answered = answers.wire(problem)
      Job.Entry(
        group = Job.Entry.Group.lift.carried(answered.group),
        `case` = Job.Entry.Case.lift.carried(answered.`case`),
        text = Job.Entry.Text.lift.carried(answered.text)
      )
    }
