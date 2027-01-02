package com.histmersion
package domain.automation.goals

import api.automation.goals.Goal as WireGoal
import domain.automation.agents.{RunService, RunState}
import domain.automation.focus.{FocusService, GoalFocus}
import domain.automation.subjects.{Goal, Subject}
import domain.automation.workflows.ObjectiveProgress
import domain.kernel.problem.{Outcome, Problem, Problems}
import util.jobs.RunJobs

import io.scalaland.chimney.dsl.*

import java.time.Clock

final class GoalBoardControllers(
    goals: GoalService,
    objectives: Vector[ObjectiveProgress],
    focus: Option[FocusService],
    runs: Option[RunService],
    titles: GoalsFile.Titles,
    settings: GoalBoard.Settings,
    clock: Clock
):
  def board: Either[Problems, WireGoal.Board] =
    for
      state <- goals.snapshot
      progress <- ObjectiveProgress.gathered(objectives, state.goals.map(_.goal.slug).toSet)
      rows <- focus.fold[Either[Problems, Vector[FocusService.Row]]](Right(Vector.empty))(_.state.map(_.rows))
      running <- runs.fold[Either[Problems, Vector[RunService.Record]]](Right(Vector.empty))(
        _.recent(Set(RunState.Running), RunJobs.Stamp.now(clock))
      )
      since = GoalBoard.At.since(clock, settings.recentDays)
      lanes = GoalBoard.lanes(state, GoalBoardControllers.facts(state, progress, rows, running), since)
      named <- GoalBoardControllers.titled(lanes, titles)
    yield WireGoal.Board(
      columns = GoalBoard.columns.map(status => WireGoal.Status.lift.carried(status.wire)),
      lanes = lanes.map(lane => GoalBoardControllers.lane(lane, named)),
      since = WireGoal.At.lift.carried(since),
      depthShown = WireGoal.Board.Depth.lift.rewrapped(settings.depthShown)
    )

object GoalBoardControllers:
  enum Refused extends Problem derives CanEqual:
    case Unavailable

    def outcome: Outcome = this match
      case Unavailable => Outcome.Unavailable

  def facts(
      state: GoalService.State,
      progress: Map[Goal.Slug, ObjectiveProgress.Facts],
      rows: Vector[FocusService.Row],
      running: Vector[RunService.Record]
  ): Map[Goal.Slug, GoalBoard.Facts] =
    val focused = rows.map(row => GoalService.State.canonical(state, row.goal) -> GoalBoard.Focus.of(row)).toMap
    val working = running
      .filter(_.state == RunState.Running)
      .flatMap(_.row.specification.goal)
      .map(goal => GoalService.State.canonical(state, Goal.Slug.lift.rewrapped(goal)))
      .groupBy(identity)
      .view
      .mapValues(GoalBoard.Count.size)
      .toMap
    state.goals
      .map(_.goal.slug)
      .map(slug =>
        val found = progress.getOrElse(slug, ObjectiveProgress.Facts.none)
        slug -> GoalBoard.Facts(
          progress = GoalBoard.Progress.of(found),
          sources = GoalBoard.Count.lift.rewrapped(found.sources),
          focus = focused.getOrElse(slug, GoalBoard.Focus.none),
          working = working.getOrElse(slug, GoalBoard.Count.none)
        )
      )
      .toMap

  private def titled(
      lanes: Vector[GoalBoard.Lane],
      titles: GoalsFile.Titles
  ): Either[Problems, Map[Subject, GoalsFile.Title]] =
    val refs = lanes.flatMap(_.cards).flatMap(_.recent).map(_.article).toSet
    if refs.isEmpty then Right(Map.empty) else titles.titles(Goal.Link.Kind.Article, refs)

  private def lane(lane: GoalBoard.Lane, named: Map[Subject, GoalsFile.Title]): WireGoal.Board.Lane =
    WireGoal.Board.Lane(
      root = lane.root.map(WireGoal.Slug.lift.carried(_)),
      cards = lane.cards.map(found => card(found, named))
    )

  private def pinned(pin: GoalFocus.Pin): WireGoal.Board.Flag = pin match
    case GoalFocus.Pin.Pinned   => WireGoal.Board.Flag(literal = true)
    case GoalFocus.Pin.Unpinned => WireGoal.Board.Flag(literal = false)

  private def active(active: GoalFocus.Active): WireGoal.Board.Flag = active match
    case GoalFocus.Active.Active   => WireGoal.Board.Flag(literal = true)
    case GoalFocus.Active.Inactive => WireGoal.Board.Flag(literal = false)

  private def card(found: GoalBoard.Card, named: Map[Subject, GoalsFile.Title]): WireGoal.Board.Card =
    WireGoal.Board.Card(
      goal = GoalControllers.wire(found.goal, found.parent),
      depth = WireGoal.Board.Depth.lift.rewrapped(found.depth),
      own = found.facts.progress.transformInto[WireGoal.Board.Progress],
      rollup = found.rollup.transformInto[WireGoal.Board.Progress],
      sources = WireGoal.Count.lift.rewrapped(found.facts.sources),
      spread = found.spread.map(spread =>
        WireGoal.Board.Spread(
          status = WireGoal.Status.lift.carried(spread.status.wire),
          count = WireGoal.Count.lift.rewrapped(spread.count)
        )
      ),
      focus = WireGoal.Board.Focus(
        pinned = pinned(found.facts.focus.pin),
        active = active(found.facts.focus.active),
        priority = WireGoal.Board.Priority.lift.rewrapped(found.facts.focus.priority)
      ),
      working = WireGoal.Board.Working(
        own = WireGoal.Count.lift.rewrapped(found.facts.working),
        within = WireGoal.Count.lift.rewrapped(found.working)
      ),
      recent = WireGoal.Board.Recent(
        own = found.recent.map(recent =>
          WireGoal.Board.Article(
            slug = WireGoal.Link.Ref.lift.carried(recent.article),
            title = named.get(recent.article).map(WireGoal.Link.Title.lift.carried(_)),
            linkedAt = WireGoal.At.lift.carried(recent.linkedAt)
          )
        ),
        within = WireGoal.Count.lift.rewrapped(found.recentWithin)
      )
    )
