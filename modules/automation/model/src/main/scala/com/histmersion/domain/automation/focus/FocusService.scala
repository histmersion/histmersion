package com.histmersion
package domain.automation.focus

import domain.automation.goals.GoalService
import domain.automation.subjects.Goal
import domain.automation.worklists.{QueueItem, QueueService}
import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, Transactor, WriteTx}
import domain.kernel.problem.Problems
import kernel.Newtype
import util.database.{SharedState, SharedTransactor}
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import java.time.Clock

trait FocusService:
  def state: Either[Problems, FocusService.State]
  def pinned(goal: Goal.Slug, pin: GoalFocus.Pin)(using Creator): Either[Problems, FocusService.Row]
  def prioritised(goal: Goal.Slug, priority: GoalFocus.Level)(using Creator): Either[Problems, FocusService.Row]
  def capped(max: Option[GoalFocus.Count])(using Creator): Either[Problems, Option[GoalFocus.Count]]
  def joined(goal: Goal.Slug, why: FocusService.Why)(using Creator): Either[Problems, FocusService.Change]
  def left(goal: Goal.Slug, why: FocusService.Why)(using Creator): Either[Problems, FocusService.Change]

object FocusService:
  type Why = Why.T
  object Why extends Newtype[String, Pure]

  final case class Row(
      goal: Goal.Slug,
      active: GoalFocus.Active,
      pin: GoalFocus.Pin,
      priority: GoalFocus.Level,
      since: Option[GoalFocus.At],
      why: Option[Why],
      left: Option[GoalFocus.At],
      leftWhy: Option[Why]
  ) derives CanEqual

  object Row:
    def fresh(goal: Goal.Slug): Row =
      Row(
        goal,
        GoalFocus.Active.Inactive,
        GoalFocus.Pin.Unpinned,
        GoalFocus.Level.none,
        since = None,
        why = None,
        left = None,
        leftWhy = None
      )

  final case class State(rows: Vector[Row], max: Option[GoalFocus.Count]) derives CanEqual

  object State:
    def empty: State = State(Vector.empty, None)

  enum Change derives CanEqual:
    case Recorded(row: Row)
    case Unchanged(row: Row)

  trait Repository:
    def rows(using ReadTx): Either[Problems, Vector[Row]]
    def claimed(goal: Goal.Slug)(using WriteTx): Either[Problems, Row]
    def locked(goal: Goal.Slug)(using WriteTx): Either[Problems, Option[Row]]
    def written(row: Row)(using WriteTx): Either[Problems, Row]
    def max(using ReadTx): Either[Problems, Option[GoalFocus.Count]]
    def capped(max: Option[GoalFocus.Count])(using WriteTx): Either[Problems, Option[GoalFocus.Count]]

  def apply(
      transactor: Transactor,
      shared: SharedTransactor,
      repository: Repository,
      goals: GoalService,
      queues: QueueService,
      clock: Clock
  ): FocusService =
    Implementation(transactor, shared, repository, goals, queues, clock)

  private enum Known derives CanEqual:
    case Required, Optional

  private enum Absent derives CanEqual:
    case Claim, Skip

  private def joining(row: Row, why: Why, at: GoalFocus.At): Change = row.active match
    case GoalFocus.Active.Active   => Change.Unchanged(row)
    case GoalFocus.Active.Inactive =>
      Change.Recorded(
        row
          .modify(_.active)
          .setTo(GoalFocus.Active.Active)
          .modify(_.since)
          .setTo(Some(at))
          .modify(_.why)
          .setTo(Some(why))
      )

  private def leaving(row: Row, why: Why, at: GoalFocus.At): Change = row.active match
    case GoalFocus.Active.Inactive => Change.Unchanged(row)
    case GoalFocus.Active.Active   =>
      Change.Recorded(
        row
          .modify(_.active)
          .setTo(GoalFocus.Active.Inactive)
          .modify(_.left)
          .setTo(Some(at))
          .modify(_.leftWhy)
          .setTo(Some(why))
      )

  private def row(change: Change): Row = change match
    case Change.Recorded(row)  => row
    case Change.Unchanged(row) => row

  private def known(goals: GoalService, goal: Goal.Slug, asked: Known): Either[Problems, Unit] = asked match
    case Known.Optional => Right(())
    case Known.Required =>
      goals.snapshot.flatMap(state =>
        GoalService.State
          .located(state, goal)
          .toRight(NonEmptyVector.one(GoalService.Refused.Missing))
          .map(_ => ())
      )

  private def noted(queues: QueueService, clock: Clock, goal: Option[Goal.Slug], text: QueueItem.Text)(using
      Creator
  ): Either[Problems, Unit] =
    queues
      .addition(
        QueueItem.Addition(
          list = QueueItem.List.Log,
          text = text,
          topic = Some(QueueItem.Topic.day(clock)),
          status = QueueItem.Status.Open,
          reason = None,
          createdAt = None,
          goal = goal,
          job = None
        )
      )
      .map(_ => ())

  final private class Implementation(
      transactor: Transactor,
      shared: SharedTransactor,
      repository: Repository,
      goals: GoalService,
      queues: QueueService,
      clock: Clock
  ) extends FocusService:
    def state: Either[Problems, State] =
      transactor.read(for
        rows <- repository.rows
        max <- repository.max
      yield State(rows, max))

    private def changed(goal: Goal.Slug, asked: Known, absent: Absent)(change: Row => Change)(
        said: Row => QueueItem.Text
    )(using Creator): Either[Problems, Change] =
      shared.atomically {
        for
          _ <- known(goals, goal, asked)
          result <- transactor.write {
            val found = absent match
              case Absent.Claim => repository.claimed(goal)
              case Absent.Skip  => repository.locked(goal).map(_.getOrElse(Row.fresh(goal)))
            found.flatMap(current =>
              change(current) match
                case Change.Recorded(row)  => repository.written(row).map(Change.Recorded(_))
                case Change.Unchanged(row) => Right(Change.Unchanged(row))
            )
          }
          _ <- result match
            case Change.Recorded(row) => noted(queues, clock, Some(goal), said(row))
            case Change.Unchanged(_)  => Right(())
        yield result
      }

    def pinned(goal: Goal.Slug, pin: GoalFocus.Pin)(using Creator): Either[Problems, Row] =
      changed(goal, Known.Required, Absent.Claim)(found => Change.Recorded(found.modify(_.pin).setTo(pin)))(
        Lines.pinned(_)
      ).map(row)

    def prioritised(goal: Goal.Slug, priority: GoalFocus.Level)(using Creator): Either[Problems, Row] =
      changed(goal, Known.Required, Absent.Claim)(found => Change.Recorded(found.modify(_.priority).setTo(priority)))(
        Lines.prioritised(_)
      ).map(row)

    def capped(max: Option[GoalFocus.Count])(using Creator): Either[Problems, Option[GoalFocus.Count]] =
      shared.atomically {
        for
          kept <- transactor.write(repository.capped(max))
          _ <- noted(queues, clock, None, Lines.capped(kept))
        yield kept
      }

    def joined(goal: Goal.Slug, why: Why)(using Creator): Either[Problems, Change] =
      changed(goal, Known.Optional, Absent.Claim)(joining(_, why, GoalFocus.At.at(clock)))(Lines.joined(_))

    def left(goal: Goal.Slug, why: Why)(using Creator): Either[Problems, Change] =
      changed(goal, Known.Optional, Absent.Skip)(leaving(_, why, GoalFocus.At.at(clock)))(Lines.left(_))

  final class InMemory(shared: SharedState[State], goals: GoalService, queues: QueueService, clock: Clock)
      extends FocusService:
    def state: Either[Problems, State] = Right(sorted(shared.get()))

    private def sorted(state: State): State = state.modify(_.rows).using(_.sortBy(found => Lines.of(found.goal)))

    private def changed(goal: Goal.Slug, asked: Known, absent: Absent)(change: Row => Change)(
        said: Row => QueueItem.Text
    )(using Creator): Either[Problems, Change] = shared.atomically {
      for
        _ <- known(goals, goal, asked)
        stored = shared.get().rows.find(_.goal == goal)
        result = change(stored.getOrElse(Row.fresh(goal)))
        kept = result match
          case Change.Recorded(row)                                              => Some(row)
          case Change.Unchanged(row) if stored.isEmpty && absent == Absent.Claim => Some(row)
          case Change.Unchanged(_)                                               => None
        _ = kept.foreach { row =>
          val _ = shared.updateAndGet(_.modify(_.rows).using(rows => rows.filterNot(_.goal == goal) :+ row))
        }
        _ <- result match
          case Change.Recorded(row) => noted(queues, clock, Some(goal), said(row))
          case Change.Unchanged(_)  => Right(())
      yield result
    }

    def pinned(goal: Goal.Slug, pin: GoalFocus.Pin)(using Creator): Either[Problems, Row] =
      changed(goal, Known.Required, Absent.Claim)(found => Change.Recorded(found.modify(_.pin).setTo(pin)))(
        Lines.pinned(_)
      ).map(row)

    def prioritised(goal: Goal.Slug, priority: GoalFocus.Level)(using Creator): Either[Problems, Row] =
      changed(goal, Known.Required, Absent.Claim)(found => Change.Recorded(found.modify(_.priority).setTo(priority)))(
        Lines.prioritised(_)
      ).map(row)

    def capped(max: Option[GoalFocus.Count])(using Creator): Either[Problems, Option[GoalFocus.Count]] =
      shared.atomically {
        val _ = shared.updateAndGet(_.modify(_.max).setTo(max))
        noted(queues, clock, None, Lines.capped(max)).map(_ => max)
      }

    def joined(goal: Goal.Slug, why: Why)(using Creator): Either[Problems, Change] =
      changed(goal, Known.Optional, Absent.Claim)(joining(_, why, GoalFocus.At.at(clock)))(Lines.joined(_))

    def left(goal: Goal.Slug, why: Why)(using Creator): Either[Problems, Change] =
      changed(goal, Known.Optional, Absent.Skip)(leaving(_, why, GoalFocus.At.at(clock)))(Lines.left(_))

  private object Lines extends Newtype[String, Pure]:
    private[FocusService] def of(goal: Goal.Slug): String = unwrap(lift.carried(goal))
    private def line(text: String): QueueItem.Text = QueueItem.Text.lift.carried(carry(text))
    private[FocusService] def pinned(row: Row): QueueItem.Text = row.pin match
      case GoalFocus.Pin.Pinned   => line(s"focus: goal ${of(row.goal)} pinned")
      case GoalFocus.Pin.Unpinned => line(s"focus: goal ${of(row.goal)} unpinned")
    private[FocusService] def prioritised(row: Row): QueueItem.Text =
      line(s"focus: goal ${of(row.goal)} priority ${GoalFocus.Level.counted(row.priority).toString}")
    private[FocusService] def capped(max: Option[GoalFocus.Count]): QueueItem.Text = max match
      case Some(count) => line(s"focus: at most ${GoalFocus.Count.limit(count).toString} active goal(s)")
      case None        => line("focus: the active goals' cap back to the configured one")
    private[FocusService] def joined(row: Row): QueueItem.Text =
      line(s"focus: goal ${of(row.goal)} joined${row.why.fold("")(why => s" (${unwrap(lift.carried(why))})")}")
    private[FocusService] def left(row: Row): QueueItem.Text =
      line(s"focus: goal ${of(row.goal)} left${row.leftWhy.fold("")(why => s" (${unwrap(lift.carried(why))})")}")
