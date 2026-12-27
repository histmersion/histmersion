package com.histmersion
package domain.library.managers

import domain.automation.autopilot.AutopilotPolicy
import domain.automation.focus.FocusService
import domain.automation.goals.GoalService
import domain.automation.managers.{Manager, ManagerService}
import domain.automation.subjects.Goal
import domain.automation.worklists.{QueueItem, QueueService}
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.paging.Paging
import domain.kernel.problem.Problems
import domain.library.acquisition.{Candidate, CandidateService, Recheck, Sweeping, Worklist}
import domain.library.workflows.AcquisitionSweep
import kernel.Newtype
import kernel.boundary.text.Show.shown
import util.runtime.Live

import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.dsl.*

import java.time.Clock
import java.util.concurrent.atomic.AtomicReference

import scala.annotation.tailrec
import scala.caps.SharedCapability

final class GoalSeeding(
    goals: GoalService,
    focus: FocusService,
    managers: ManagerService,
    candidates: CandidateService,
    sweeping: Sweeping,
    backlog: WatchBacklog,
    queues: QueueService,
    settings: Live[Seeding.Settings],
    clock: Clock
) extends SharedCapability:
  private val tried = AtomicReference(Map.empty[Goal.Slug, AutopilotPolicy.At])

  def due(now: AutopilotPolicy.At)(using Granted.LibraryWrite): Either[Problems, Vector[Seeding.Sourceless]] =
    val read = settings.current
    if Seeding.Count.off(read.goalsPerTick) then Right(Vector.empty)
    else
      for
        state <- goals.snapshot
        rows <- focus.state
        listed <- managers.listed
        sourceless = Seeding.sourceless(state, rows, listed)
        swept <- GoalSeeding.all(sourceless)(found => lastSweep(found.goal).map(found -> _))
      yield Seeding.due(swept, read, now)

  def seeded(
      now: AutopilotPolicy.At
  )(using Creator, Granted.LibraryWrite): Either[Problems, Vector[GoalSeeding.Seeded]] =
    for
      chosen <- due(now)
      seeded <- GoalSeeding.all(chosen) { found =>
        val _ = tried.updateAndGet(_.updated(found.goal, now))
        seed(found)
      }
      _ <-
        if seeded.flatMap(_.swept).isEmpty then Right(())
        else logged(GoalSeeding.Lines.ticked(seeded.flatMap(_.swept)))
    yield seeded

  def seed(found: Seeding.Sourceless)(using Creator, Granted.LibraryWrite): Either[Problems, GoalSeeding.Seeded] =
    val goal = Worklist.Goal.lift.carried(found.goal)
    sweeping.sweep(goal, Recheck.Mode.Apply, summon[Creator]) match
      case Left(problems) => Right(GoalSeeding.Seeded.Unswept(found.goal, problems))
      case Right(report)  =>
        for
          open <- openAccess(goal, Candidate.Offset.start, Vector.empty, settings.current.ingestPerGoal)
          placed <- GoalSeeding.all(open)(candidate =>
            backlog.parked(found.watcher, parked(found.goal, candidate), None)
          )
          _ <-
            if open.isEmpty then Right(Candidate.Count(0))
            else candidates.mark(open.map(_.id), Candidate.State.Queued)
          sweep = GoalSeeding.Sweep(
            found.goal,
            found = report.found,
            added = report.added,
            GoalSeeding.Queued.of(placed.filter(_ == AcquisitionSweep.Backlog.Placement.Waiting))
          )
          _ <- managers.appended(
            Manager.Event.Written(
              found.watcher,
              None,
              None,
              Manager.Event.Kind.Swept,
              GoalSeeding.Lines.event(sweep)
            )
          )
        yield GoalSeeding.Seeded.Swept(sweep)

  private def lastSweep(goal: Goal.Slug)(using Granted.LibraryWrite): Either[Problems, Option[AutopilotPolicy.At]] =
    candidates
      .watches(Worklist.Goal.lift.carried(goal))
      .map(watches =>
        (watches.flatMap(_.lastRun).map(AutopilotPolicy.At.lift.rewrapped(_)) ++ tried.get().get(goal)).maxOption
      )

  @tailrec private def openAccess(
      goal: Worklist.Goal,
      offset: Candidate.Offset,
      found: Vector[Candidate],
      wanted: Seeding.Count
  )(using Granted.LibraryWrite): Either[Problems, Vector[Candidate]] =
    if Seeding.Count.reached(found, wanted) then Right(Seeding.Count.first(found, wanted))
    else
      candidates.list(CandidateService.Asked(Some(goal), Candidate.State.New, GoalSeeding.page, offset)) match
        case Left(problems) => Left(problems)
        case Right(page)    =>
          val kept = found ++ page.candidates.filter(_.isOa == Candidate.OpenAccess.Open)
          page.next match
            case Some(next) => openAccess(goal, next, kept, wanted)
            case None       => Right(Seeding.Count.first(kept, wanted))

  private def parked(goal: Goal.Slug, candidate: Candidate): IngestBacklog.Parked =
    candidate
      .into[IngestBacklog.Parked]
      .withFieldConst(_.goals, Vector(goal))
      .withFieldConst(_.why, GoalSeeding.why)
      .withFieldConst(_.foundBy, None)
      .withFieldConst(_.acquireText, None)
      .transform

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

object GoalSeeding:
  type Queued = Queued.T
  object Queued extends Newtype[Int, Pure]:
    def of[A](placed: Vector[A]): Queued = carry(placed.size)

  final case class Sweep(goal: Goal.Slug, found: Candidate.Count, added: Candidate.Count, queued: Queued)
      derives CanEqual

  enum Seeded derives CanEqual:
    case Swept(sweep: Sweep)
    case Unswept(goal: Goal.Slug, problems: Problems)

    private[managers] def swept: Option[Sweep] = this match
      case Swept(sweep)  => Some(sweep)
      case Unswept(_, _) => None

  def creator: Creator = LibraryKinds.creator(Creator.Workflow("seed-before-plan"))

  private def page: Paging.Size = Paging.Size(100)

  private def why: IngestBacklog.Why =
    IngestBacklog.Why("seed before the plan: a legal open-access candidate of the goal's own search (no model)")

  private def all[A, B](values: Vector[A])(step: A => Either[Problems, B]): Either[Problems, Vector[B]] =
    @tailrec def loop(rest: List[A], done: Vector[B]): Either[Problems, Vector[B]] = rest match
      case Nil          => Right(done)
      case head :: tail =>
        step(head) match
          case Left(problems) => Left(problems)
          case Right(value)   => loop(tail, done :+ value)
    loop(values.toList, Vector.empty)

  private object Lines extends Newtype[String, Pure]:
    private def said(sweep: Sweep): String =
      s"${sweep.goal.shown}: ${sweep.found.shown} found, ${sweep.added.shown} new candidate(s), " +
        s"${sweep.queued.shown} legal open-access work(s) queued for ingest (the plan is not needed for this)"
    def event(sweep: Sweep): Manager.Event.Text =
      Manager.Event.Text.lift.carried(carry(s"seed before the plan — ${said(sweep)}"))
    def ticked(sweeps: Vector[Sweep]): QueueItem.Text =
      QueueItem.Text.lift.carried(carry(s"seed before the plan: ${sweeps.map(said).mkString("; ")}"))
