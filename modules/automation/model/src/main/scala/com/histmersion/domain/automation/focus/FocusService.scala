package com.histmersion
package domain.automation.focus

import domain.automation.subjects.Goal
import domain.kernel.database.{ReadTx, Transactor, WriteTx}
import domain.kernel.problem.Problems
import kernel.Newtype
import util.database.SharedState

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import java.time.Clock

trait FocusService:
  def state: Either[Problems, FocusService.State]
  def pinned(goal: Goal.Slug, pin: GoalFocus.Pin): Either[Problems, FocusService.Row]
  def prioritised(goal: Goal.Slug, priority: GoalFocus.Level): Either[Problems, FocusService.Row]
  def capped(max: Option[GoalFocus.Count]): Either[Problems, Option[GoalFocus.Count]]
  def joined(goal: Goal.Slug, why: FocusService.Why): Either[Problems, FocusService.Change]
  def left(goal: Goal.Slug, why: FocusService.Why): Either[Problems, FocusService.Change]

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
    def row(goal: Goal.Slug)(using ReadTx): Either[Problems, Option[Row]]
    def written(row: Row)(using WriteTx): Either[Problems, Row]
    def max(using ReadTx): Either[Problems, Option[GoalFocus.Count]]
    def capped(max: Option[GoalFocus.Count])(using WriteTx): Either[Problems, Option[GoalFocus.Count]]

  def apply(transactor: Transactor, repository: Repository, clock: Clock): FocusService =
    Implementation(transactor, repository, clock)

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

  final private class Implementation(transactor: Transactor, repository: Repository, clock: Clock) extends FocusService:
    def state: Either[Problems, State] =
      transactor.read(for
        rows <- repository.rows
        max <- repository.max
      yield State(rows, max))

    private def changed(goal: Goal.Slug)(change: Row => Change): Either[Problems, Change] =
      transactor.write {
        repository.row(goal).flatMap { found =>
          change(found.getOrElse(Row.fresh(goal))) match
            case Change.Recorded(row)  => repository.written(row).map(Change.Recorded(_))
            case Change.Unchanged(row) => Right(Change.Unchanged(row))
        }
      }

    private def row(change: Either[Problems, Change]): Either[Problems, Row] = change.map {
      case Change.Recorded(row)  => row
      case Change.Unchanged(row) => row
    }

    def pinned(goal: Goal.Slug, pin: GoalFocus.Pin): Either[Problems, Row] =
      row(changed(goal)(found => Change.Recorded(found.modify(_.pin).setTo(pin))))

    def prioritised(goal: Goal.Slug, priority: GoalFocus.Level): Either[Problems, Row] =
      row(changed(goal)(found => Change.Recorded(found.modify(_.priority).setTo(priority))))

    def capped(max: Option[GoalFocus.Count]): Either[Problems, Option[GoalFocus.Count]] =
      transactor.write(repository.capped(max))

    def joined(goal: Goal.Slug, why: Why): Either[Problems, Change] =
      changed(goal)(joining(_, why, GoalFocus.At.at(clock)))

    def left(goal: Goal.Slug, why: Why): Either[Problems, Change] =
      changed(goal)(leaving(_, why, GoalFocus.At.at(clock)))

  final class InMemory(shared: SharedState[State], clock: Clock) extends FocusService:
    def state: Either[Problems, State] = Right(sorted(shared.get()))

    private def sorted(state: State): State = state.modify(_.rows).using(_.sortBy(found => Slugs.of(found.goal)))

    private def changed(goal: Goal.Slug)(change: Row => Change): Either[Problems, Change] = shared.atomically {
      val found = shared.get().rows.find(_.goal == goal).getOrElse(Row.fresh(goal))
      change(found) match
        case recorded @ Change.Recorded(row) =>
          val _ = shared.updateAndGet(_.modify(_.rows).using(rows => rows.filterNot(_.goal == goal) :+ row))
          Right(recorded)
        case unchanged @ Change.Unchanged(_) => Right(unchanged)
    }

    private def row(change: Either[Problems, Change]): Either[Problems, Row] = change.map {
      case Change.Recorded(row)  => row
      case Change.Unchanged(row) => row
    }

    def pinned(goal: Goal.Slug, pin: GoalFocus.Pin): Either[Problems, Row] =
      row(changed(goal)(found => Change.Recorded(found.modify(_.pin).setTo(pin))))

    def prioritised(goal: Goal.Slug, priority: GoalFocus.Level): Either[Problems, Row] =
      row(changed(goal)(found => Change.Recorded(found.modify(_.priority).setTo(priority))))

    def capped(max: Option[GoalFocus.Count]): Either[Problems, Option[GoalFocus.Count]] = shared.atomically {
      val _ = shared.updateAndGet(_.modify(_.max).setTo(max))
      Right(max)
    }

    def joined(goal: Goal.Slug, why: Why): Either[Problems, Change] =
      changed(goal)(joining(_, why, GoalFocus.At.at(clock)))

    def left(goal: Goal.Slug, why: Why): Either[Problems, Change] =
      changed(goal)(leaving(_, why, GoalFocus.At.at(clock)))

  private object Slugs extends Newtype[String, Pure]:
    private[FocusService] def of(goal: Goal.Slug): String = unwrap(lift.carried(goal))
