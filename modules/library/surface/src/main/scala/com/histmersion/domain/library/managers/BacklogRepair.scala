package com.histmersion
package domain.library.managers

import domain.automation.agents.RunService
import domain.automation.goals.{GoalRecordService, StoredGoal}
import domain.automation.managers.{Manager, ManagerService}
import domain.automation.subjects.{Goal, Subject}
import domain.automation.worklists.{QueueItem, QueueService}
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.paging.Paging
import domain.kernel.problem.{Problem, Problems}
import domain.library.Citekey
import domain.library.acquisition.{Candidate, CandidateService, Work, Worklist, WorklistService}
import domain.library.sources.{Source, SourceService}
import domain.library.workflows.AcquisitionSweep
import kernel.Newtype
import kernel.boundary.text.Show.shown
import util.jobs.RunJobs

import io.github.iltotore.iron.constraint.any.Pure

import java.time.Clock
import java.util.UUID

import scala.annotation.tailrec
import scala.caps.SharedCapability
import scala.util.Try

final class BacklogRepair(
    backlog: WatchBacklog,
    managers: ManagerService,
    runs: RunService,
    worklist: WorklistService,
    candidates: CandidateService,
    sources: SourceService,
    goals: GoalRecordService,
    queues: QueueService,
    clock: Clock
) extends SharedCapability:
  def repair(mode: IngestBacklog.Repair.Mode, by: IngestBacklog.Repair.By)(using
      Creator,
      Granted.LibraryWrite
  ): Either[Problems, IngestBacklog.Repair.Report] =
    for
      listed <- worklist.list(Worklist.Scope.Open)
      open = listed.filter(_.status == Worklist.Status.Open)
      known <- managers.listed
      swept <- BacklogRepair.all(open)(sweptBy).map(_.flatten)
      offered <- BacklogRepair.all(swept.map(_.goal).distinct)(goal => offeredFor(goal).map(goal -> _)).map(_.toMap)
      held <- sources.holdingDois(swept.map(found => Source.Doi.lift.carried(found.doi)).toSet)
      rows <- BacklogRepair.all(swept)(found =>
        val candidate = offered.get(found.goal).flatMap(_.get(found.doi))
        val facts = IngestBacklog.Repair.Facts(
          access = candidate.fold(Candidate.OpenAccess.Closed)(_.isOa),
          watcher = found.watcher,
          standing = IngestBacklog.Repair.Standing.of(
            known.find(manager => manager.id == found.watcher && manager.kind == WatchKind.kind)
          ),
          inCorpus = held.get(Source.Doi.lift.carried(found.doi))
        )
        settled(found, candidate, IngestBacklog.Repair.action(facts), mode, by)
      )
      waiting <- waitingIn(known)
      report = IngestBacklog.Repair.Report(
        mode,
        rows,
        untouched = IngestBacklog.Count.counting(open.filterNot(item => swept.exists(_.item.id == item.id))),
        backlog = waiting
      )
      _ <-
        if mode == IngestBacklog.Repair.Mode.DryRun ||
          (report.moved == IngestBacklog.Count.none && report.removed == IngestBacklog.Count.none)
        then Right(())
        else logged(BacklogRepair.Lines.logged(report, by))
    yield report

  private def sweptBy(item: Worklist.Item): Either[Problems, Option[BacklogRepair.Swept]] =
    (
      item.createdBy.flatMap(BacklogRepair.Lines.runOf),
      Work.Doi.within(Work.Written.lift.carried(item.text)).headOption
    ) match
      case (Some(run), Some(doi)) =>
        runs.found(run) match
          case Left(problems) if problems.toVector.forall(BacklogRepair.missing) => Right(None)
          case Left(problems)                                                   => Left(problems)
          case Right(record)                                                    =>
            Right(
              record.row.specification.manager
                .filter(_ => record.row.pipeline == RunJobs.Pipeline.lift.carried(AcquisitionSweep.definition.id))
                .map(manager =>
                  BacklogRepair.Swept(
                    item,
                    doi,
                    Goal.Slug.lift.carried(record.row.target),
                    Manager.Id.lift.rewrapped(manager),
                    record.row.id
                  )
                )
            )
      case _ => Right(None)

  private def offeredFor(goal: Goal.Slug)(using Granted.LibraryWrite): Either[Problems, Map[Work.Doi, Candidate]] =
    BacklogRepair
      .all(Candidate.State.values.toVector)(state => pages(Worklist.Goal.lift.carried(goal), state))
      .map(
        _.flatten
          .flatMap(candidate =>
            Work.Doi.parsed(Work.Written.lift.carried(candidate.doi)).map(doi => doi -> candidate)
          )
          .toMap
      )

  private def pages(goal: Worklist.Goal, state: Candidate.State)(using
      Granted.LibraryWrite
  ): Either[Problems, Vector[Candidate]] =
    @tailrec def loop(offset: Candidate.Offset, found: Vector[Candidate]): Either[Problems, Vector[Candidate]] =
      candidates.list(CandidateService.Asked(Some(goal), state, Paging.Size(1000), offset)) match
        case Left(problems) => Left(problems)
        case Right(page)    =>
          page.next match
            case Some(next) => loop(next, found ++ page.candidates)
            case None       => Right(found ++ page.candidates)
    loop(Candidate.Offset.start, Vector.empty)

  private def settled(
      found: BacklogRepair.Swept,
      candidate: Option[Candidate],
      decided: IngestBacklog.Repair.Action,
      mode: IngestBacklog.Repair.Mode,
      by: IngestBacklog.Repair.By
  )(using Creator, Granted.LibraryWrite): Either[Problems, IngestBacklog.Repair.Row] =
    val row = IngestBacklog.Repair.Row(found.item.id, found.doi, Some(found.goal), found.watcher, _)
    decided match
      case IngestBacklog.Repair.Action.Keep(_) => Right(row(decided))
      case IngestBacklog.Repair.Action.Remove(citekey) =>
        if mode == IngestBacklog.Repair.Mode.DryRun then Right(row(decided))
        else
          for
            _ <- goals.link(
              found.goal,
              Goal.Link.Kind.Source,
              Subject.lift.carried(citekey),
              Some(BacklogRepair.Lines.foundBySweep)
            )
            _ <- removed(found)
          yield row(decided)
      case IngestBacklog.Repair.Action.Move(_) =>
        val key = Manager.Item.Key(found.watcher, WatchKind.ingest, Manager.Item.Target.lift.carried(found.doi))
        managers.itemFor(key).flatMap {
          case Some(entry) if !BacklogRepair.waiting(entry.status) =>
            Right(row(IngestBacklog.Repair.Action.Keep(IngestBacklog.Repair.Kept.SettledBefore(entry.id))))
          case Some(entry) if mode == IngestBacklog.Repair.Mode.DryRun =>
            Right(row(IngestBacklog.Repair.Action.Move(Some(entry.id))))
          case None if mode == IngestBacklog.Repair.Mode.DryRun => Right(row(decided))
          case existing                                         =>
            for
              _ <- existing.fold(
                backlog.parked(found.watcher, BacklogRepair.parked(found, candidate, by), Some(found.run)).map(_ => ())
              )(_ => Right(()))
              entry <- managers.itemFor(key)
              _ <- removed(found)
              _ <- managers.appended(
                Manager.Event.Written(
                  found.watcher,
                  entry.map(_.id),
                  Some(found.run),
                  Manager.Event.Kind.Evaluated,
                  BacklogRepair.Lines.moved(found, by)
                )
              )
            yield row(IngestBacklog.Repair.Action.Move(entry.map(_.id)))
        }

  private def removed(found: BacklogRepair.Swept)(using Creator, Granted.LibraryWrite): Either[Problems, Unit] =
    for
      _ <- goals.unlink(found.goal, Goal.Link.Kind.QueueItem, BacklogRepair.Lines.item(found.item.id))
      _ <- worklist.remove(found.item.id)
    yield ()

  private def waitingIn(known: Vector[Manager]): Either[Problems, IngestBacklog.Count] =
    BacklogRepair
      .all(known.filter(_.kind == WatchKind.kind))(watcher =>
        managers.items(watcher.id, Set(Manager.Item.Status.Pending, Manager.Item.Status.Held))
      )
      .map(found => IngestBacklog.Count.counting(found.flatten.filter(_.kind == WatchKind.ingest)))

  private def logged(line: QueueItem.Text)(using Creator): Either[Problems, Unit] =
    queues
      .addition(
        QueueItem.Addition(
          list = QueueItem.List.Log,
          text = line,
          topic = Some(QueueItem.Topic.day(clock)),
          status = QueueItem.Status.Open,
          reason = None,
          createdAt = None,
          goal = None,
          job = None
        )
      )
      .map(_ => ())

object BacklogRepair:
  final private case class Swept(
      item: Worklist.Item,
      doi: Work.Doi,
      goal: Goal.Slug,
      watcher: Manager.Id,
      run: Id[RunJobs.Row]
  )

  private def waiting(status: Manager.Item.Status): Boolean = status match
    case Manager.Item.Status.Pending | Manager.Item.Status.Held | Manager.Item.Status.Active => true
    case Manager.Item.Status.Done | Manager.Item.Status.Stopped | Manager.Item.Status.Failed |
        Manager.Item.Status.Cancelled =>
      false

  private def missing(problem: Problem): Boolean = problem match
    case RunJobs.Refused.Missing(_) => true
    case _                          => false

  private def parked(
      found: Swept,
      candidate: Option[Candidate],
      by: IngestBacklog.Repair.By
  ): IngestBacklog.Parked =
    IngestBacklog.Parked(
      doi = found.doi,
      title = candidate.fold(Work.Title.lift.carried(found.doi))(offered => Work.Title.lift.carried(offered.title)),
      year = candidate.flatMap(_.year),
      authors = candidate.toVector.flatMap(_.authors.map(Work.Author.lift.carried(_))),
      venue = candidate.flatMap(_.venue.map(Work.Venue.lift.carried(_))),
      goals = Vector(found.goal),
      why = Lines.why(found, by),
      foundBy = Some(IngestBacklog.FoundBy.lift.carried(Lines.written(found.run))),
      acquireText = Some(found.item.text)
    )

  private def all[A, B](values: Vector[A])(step: A => Either[Problems, B]): Either[Problems, Vector[B]] =
    @tailrec def loop(rest: List[A], done: Vector[B]): Either[Problems, Vector[B]] = rest match
      case Nil          => Right(done)
      case head :: tail =>
        step(head) match
          case Left(problems) => Left(problems)
          case Right(value)   => loop(tail, done :+ value)
    loop(values.toList, Vector.empty)

  private object Lines extends Newtype[String, Pure]:
    private def raw[A, C](value: A)(using Newtype.Lift[A, String, C]): String = unwrap(lift.carried(value))
    def runOf(job: Worklist.Job): Option[Id[RunJobs.Row]] =
      Try(UUID.fromString(raw(job).trim)).toOption.map(Id.of[RunJobs.Row])
    def written(id: Id[RunJobs.Row]): T = carry(id.shown)
    def item(id: Worklist.Id): Subject = Subject.lift.carried(carry(id.shown))
    def foundBySweep: StoredGoal.Notes = StoredGoal.Notes("found by a watcher sweep")
    def why(found: Swept, by: IngestBacklog.Repair.By): IngestBacklog.Why =
      IngestBacklog.Why.lift.carried(
        carry(s"moved from acquisition item #${found.item.id.shown} by repair-acquire (${raw(by)})")
      )
    def moved(found: Swept, by: IngestBacklog.Repair.By): Manager.Event.Text =
      Manager.Event.Text.lift.carried(
        carry(
          s"${raw(found.doi)} (ingest backlog): moved from acquisition item #${found.item.id.shown} by repair-acquire (${raw(by)})"
        )
      )
    def logged(report: IngestBacklog.Repair.Report, by: IngestBacklog.Repair.By): QueueItem.Text =
      QueueItem.Text.lift.carried(
        carry(
          (s"repair-acquire (${raw(by)}): ${report.moved.shown} legal open-access work(s) moved from the acquisition " +
            s"list into the watchers' ingest backlogs, ${report.removed.shown} in the corpus already removed, " +
            s"${report.kept.shown} kept; ${report.backlog.shown} waiting in the backlog").take(1000)
        )
      )
