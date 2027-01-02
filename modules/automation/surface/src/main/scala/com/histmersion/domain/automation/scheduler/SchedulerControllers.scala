package com.histmersion
package domain.automation.scheduler

import api.automation.goals.Goal as WireGoal
import api.automation.scheduler.{ScheduleInfo, SchedulerInfo}
import domain.automation.focus.{FocusService, GoalFocus}
import domain.automation.managers.Manager
import domain.automation.subjects.Goal
import domain.automation.workflows.ManagerKindDefinition
import domain.kernel.creator.Creator
import domain.kernel.problem.{Outcome, Problem, Problems}
import kernel.Newtype
import kernel.boundary.text.Show.shown
import operations.registry.{Caller, RequestedCreator}
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure

import java.time.{Duration, Instant}
import java.util.Locale

final class SchedulerControllers(
    scheduler: SchedulerService,
    focus: FocusService,
    goals: SchedulerControllers.Goals,
    jobs: Vector[ManagerKindDefinition.JobType],
    settings: SchedulerControllers.Settings
):
  def status(limit: Option[SchedulerInfo.Count]): Either[Problems, SchedulerInfo] =
    scheduler.status.map(found => SchedulerControllers.info(found, jobs, limit, Vector.empty))

  def schedule: Either[Problems, ScheduleInfo] = scheduler.schedule.map(SchedulerControllers.scheduled)

  def choose(asked: SchedulerInfo.Choice): Either[Problems, SchedulerInfo] =
    for
      choice <- SchedulerControllers.choice(asked.strategy)
      by = asked.by.fold(SchedulerService.By("person"))(SchedulerService.By.lift.rewrapped(_))
      found <- scheduler.choose(choice, by)
    yield
      val line = choice match
        case SchedulerService.Choice.Use(strategy) => s"strategy ${strategy.wire.shown} (by ${by.shown})"
        case SchedulerService.Choice.Default       =>
          s"strategy back to agents.scheduler.strategy (${found.settings.ranking.strategy.wire.shown}) (by ${by.shown})"
      SchedulerControllers.info(found, jobs, None, Vector(SchedulerControllers.Words.said(line)))

  def why(ref: SchedulerInfo.Ref): Either[Problems, SchedulerInfo.Why] =
    scheduler.why(SchedulerControllers.asked(ref)).map(SchedulerControllers.why)

  def stalls(days: Option[SchedulerInfo.Days]): Either[Problems, SchedulerInfo.Stalls] =
    scheduler
      .stalls(days.fold(settings.stallDays)(Stalls.Days.lift.rewrapped(_)))
      .map(SchedulerControllers.stalls)

  def shown: Either[Problems, SchedulerInfo.Focus] =
    for
      state <- focus.state
      facts <- goals.facts(state)
    yield
      val max = state.max.getOrElse(settings.max)
      val plan = GoalFocus.plan(facts, GoalFocus.Count.limited(max), settings.minSources)
      val byGoal = facts.map(found => found.goal -> found).toMap
      SchedulerInfo.Focus(
        max = Some(SchedulerInfo.Count.lift.rewrapped(max)),
        from = SchedulerControllers.Words.said(if state.max.isDefined then "person" else "config"),
        active = plan.active.map(SchedulerControllers.focused(_, byGoal)),
        queued = GoalFocus.Count.first(plan.queued, settings.queueShown).map(SchedulerControllers.focused(_, byGoal)),
        queuedTotal = SchedulerInfo.Count.lift.rewrapped(GoalFocus.Count.size(plan.queued)),
        inForce = SchedulerInfo.Flag(literal = false)
      )

  def focused(asked: SchedulerInfo.FocusSet, caller: Caller): Either[Problems, SchedulerInfo.Focus] =
    RequestedCreator.of(caller).flatMap(creator => refocused(asked)(using creator))

  private def refocused(asked: SchedulerInfo.FocusSet)(using Creator): Either[Problems, SchedulerInfo.Focus] =
    val action = SchedulerControllers.Words.action(asked.action)
    val goal =
      asked.goal.map(Goal.Slug.lift.rewrapped(_)).toRight(NonEmptyVector.one(SchedulerControllers.Refused.NoGoal))
    val changed: Either[Problems, Unit] = action match
      case "pin"      => goal.flatMap(slug => focus.pinned(slug, GoalFocus.Pin.Pinned)).map(_ => ())
      case "unpin"    => goal.flatMap(slug => focus.pinned(slug, GoalFocus.Pin.Unpinned)).map(_ => ())
      case "priority" =>
        goal
          .flatMap(slug =>
            focus.prioritised(slug, asked.value.fold(GoalFocus.Level.none)(GoalFocus.Level.lift.rewrapped(_)))
          )
          .map(_ => ())
      case "max" => focus.capped(asked.value.map(GoalFocus.Count.lift.rewrapped(_))).map(_ => ())
      case _     => Left(NonEmptyVector.one(SchedulerControllers.Refused.UnknownAction(asked.action)))
    changed.flatMap(_ => shown)

object SchedulerControllers:
  trait Goals:
    def facts(state: FocusService.State): Either[Problems, Vector[GoalFocus.Facts]]

  final case class Settings(
      max: GoalFocus.Count,
      queueShown: GoalFocus.Count,
      stallDays: Stalls.Days,
      minSources: GoalFocus.Count
  ) derives CanEqual

  enum Refused extends Problem derives CanEqual:
    case UnknownStrategy(asked: SchedulerInfo.Strategy)
    case UnknownAction(asked: SchedulerInfo.Action)
    case NoGoal

    def outcome: Outcome = Outcome.Usage

  private def choice(asked: SchedulerInfo.Strategy): Either[Problems, SchedulerService.Choice] =
    val wire = Words.wire(asked)
    if Words.strategy(asked) == "default" then Right(SchedulerService.Choice.Default)
    else
      Ranking.Strategy
        .read(wire)
        .map(SchedulerService.Choice.Use(_))
        .toRight(NonEmptyVector.one(Refused.UnknownStrategy(asked)))

  private def asked(ref: SchedulerInfo.Ref): SchedulerService.Asked =
    Words.number(ref) match
      case Some(id) => SchedulerService.Asked.Item(id)
      case None     => SchedulerService.Asked.Target(Manager.Item.Target.lift.rewrapped(Words.trimmed(ref)))

  private def info(
      status: SchedulerService.Status,
      jobs: Vector[ManagerKindDefinition.JobType],
      limit: Option[SchedulerInfo.Count],
      changes: Vector[SchedulerInfo.Text]
  ): SchedulerInfo =
    val decision = status.decision
    val shown = limit.fold(50)(Words.count).max(0)
    val ranking = status.settings.ranking
    SchedulerInfo(
      strategy = SchedulerInfo.Strategy.lift.rewrapped(decision.strategy.wire),
      from =
        SchedulerControllers.Words.said(if decision.from == SchedulerService.From.Person then "person" else "config"),
      changedBy = status.chosen.flatMap(_.by).map(SchedulerInfo.Text.lift.rewrapped(_)),
      mode = SchedulerControllers.Words.said(if decision.mode == SchedulerService.Mode.Live then "live" else "dry"),
      maxRuns = SchedulerInfo.Count.lift.rewrapped(status.settings.maxRuns),
      occupied = SchedulerInfo.Count.lift.rewrapped(decision.snapshot.occupied),
      types = jobs.map(job =>
        SchedulerInfo.Job(
          job = SchedulerInfo.Kind.lift.rewrapped(job.wire),
          label = SchedulerInfo.Text.lift.rewrapped(job.label),
          weight = SchedulerInfo.Level.lift.rewrapped(ranking.weights.getOrElse(job.wire, job.weight)),
          priority = SchedulerInfo.Level.lift.rewrapped(ranking.priorities.getOrElse(job.wire, job.priority)),
          recent =
            SchedulerInfo.Count.lift.rewrapped(Snapshot.Count.size(decision.snapshot.recent.filter(_ == job.wire))),
          waiting = SchedulerInfo.Count.lift.rewrapped(
            Snapshot.Count.size(decision.waiting.filter(_.candidate.job.wire == job.wire))
          )
        )
      ),
      started = decision.started.map(started =>
        line(started.candidate, None, SchedulerInfo.Code("started"), reason(started.reason), None)
      ),
      waiting = decision.waiting
        .take(shown)
        .map(waiting =>
          val (code, text) = blocked(waiting.why)
          line(
            waiting.candidate,
            Some(waiting.ranked),
            code,
            text,
            Some(SchedulerInfo.Count.lift.rewrapped(waiting.position))
          )
        ),
      waitingTotal = SchedulerInfo.Count.lift.rewrapped(Snapshot.Count.size(decision.waiting)),
      draining = Flags.of(decision.snapshot.drain == Pass.Drain.Draining),
      settings = Vector(
        Words.said(s"aging: 1 level per ${ranking.agingHours.shown} h"),
        Words.said(s"max wait ${ranking.maxWaitHours.shown} h"),
        Words.said(s"min share ${ranking.minShare.shown} permille"),
        Words.said(s"gathering places ${ranking.gatheringSlots.shown}"),
        Words.said(s"pool overcommit ${status.settings.overcommit.shown} %")
      ),
      changes = changes,
      strategies = Ranking.Strategy.values.toVector.map(strategy =>
        SchedulerInfo.Offered(SchedulerInfo.Strategy.lift.rewrapped(strategy.wire), described(strategy))
      ),
      pools = (decision.snapshot.poolCaps.keySet ++ decision.snapshot.poolBusy.keySet).toVector.sorted.map(pool =>
        SchedulerInfo.PoolUse(
          pool = SchedulerInfo.Text.lift.rewrapped(pool),
          used = SchedulerInfo.Count.lift.rewrapped(decision.snapshot.poolBusy.getOrElse(pool, Pass.Places.none)),
          cap = decision.snapshot.poolCaps.get(pool).map(SchedulerInfo.Count.lift.rewrapped(_))
        )
      ),
      forPerson = SchedulerInfo.Count.lift.rewrapped(
        Snapshot.Count.size(decision.waiting.filter(_.why == Pass.Why.WaitsFor))
      ),
      lastPass = status.lastPass.map(Moments.at),
      lastPassSeconds = status.lastPass.map(time => Moments.age(time = time, now = status.at))
    )

  private def described(strategy: Ranking.Strategy): SchedulerInfo.Text = strategy match
    case Ranking.Strategy.TypeBalanced =>
      SchedulerInfo.Text("each job type gets its weighted share of the places; the oldest waiting first within a type")
    case Ranking.Strategy.GoalFirst =>
      SchedulerInfo.Text("the work of the highest-priority goal first; job types only break ties")

  private def line(
      candidate: Snapshot.Candidate,
      ranked: Option[Ranking.Ranked],
      code: SchedulerInfo.Code,
      why: SchedulerInfo.Text,
      position: Option[SchedulerInfo.Count]
  ): SchedulerInfo.Line =
    SchedulerInfo.Line(
      item = SchedulerInfo.ItemId.lift.rewrapped(candidate.item.id),
      manager = SchedulerInfo.Manager.lift.rewrapped(candidate.manager.id),
      kind = SchedulerInfo.Kind.lift.rewrapped(candidate.item.kind),
      job = SchedulerInfo.Kind.lift.rewrapped(candidate.job.wire),
      target = SchedulerInfo.Target.lift.rewrapped(candidate.item.target),
      goal = candidate.goal.map(WireGoal.Slug.lift.rewrapped(_)),
      priority = ranked.fold(SchedulerInfo.Level.lift.rewrapped(candidate.goalPriority))(found =>
        SchedulerInfo.Level.lift.rewrapped(found.effective)
      ),
      waitedMinutes =
        ranked.fold(SchedulerInfo.Minutes(0L))(found => SchedulerInfo.Minutes.lift.rewrapped(found.waited)),
      code = code,
      why = why,
      position = position
    )

  def blocked(why: Pass.Why): (SchedulerInfo.Code, SchedulerInfo.Text) = why match
    case Pass.Why.Budget =>
      (SchedulerInfo.Code("budget"), SchedulerInfo.Text("the day's or the month's budget is spent"))
    case Pass.Why.Starved  => (SchedulerInfo.Code("starved"), SchedulerInfo.Text("no usable model serves its role"))
    case Pass.Why.Draining =>
      (SchedulerInfo.Code("draining"), SchedulerInfo.Text("the autopilot drains: nothing new starts"))
    case Pass.Why.WaitsFor => (SchedulerInfo.Code("waits-for"), SchedulerInfo.Text("it waits for its plan or filter"))
    case Pass.Why.ArticlesInProgress =>
      (SchedulerInfo.Code("articles-in-progress"), SchedulerInfo.Text("its goal's articles are still in progress"))
    case Pass.Why.UnfinishedGoals =>
      (SchedulerInfo.Code("unfinished-goals"), SchedulerInfo.Text("too many planned goals are unfinished"))
    case Pass.Why.PoolFull(pool) =>
      (SchedulerInfo.Code("pool-full"), Words.said(s"plan pool ${pool.shown} has no call free"))
    case Pass.Why.ManagerFull(manager) =>
      (SchedulerInfo.Code("manager-full"), Words.said(s"its manager ${manager.shown} runs its most at once"))
    case Pass.Why.NoPlaceFree =>
      (SchedulerInfo.Code("no-place"), SchedulerInfo.Text("no place is free (agents.max-concurrent-runs)"))
    case Pass.Why.Busy => (SchedulerInfo.Code("busy"), SchedulerInfo.Text("another item writes the same target"))

  private def reason(reason: Ranking.Reason): SchedulerInfo.Text = reason match
    case Ranking.Reason.Overdue(waited)    => Words.said(s"it waited ${waited.shown} minutes, past max-wait-hours")
    case Ranking.Reason.Share(job, window) =>
      Words.said(s"job type ${job.shown} had no start among the last ${window.shown}")
    case Ranking.Reason.Gathering        => SchedulerInfo.Text("a place kept for goals still gathering sources")
    case Ranking.Reason.Chosen(strategy) => Words.said(s"chosen by ${strategy.wire.shown}")
    case Ranking.Reason.Unweighted       => SchedulerInfo.Text("the highest priority, then the oldest")

  private def why(explanation: SchedulerService.Explanation): SchedulerInfo.Why =
    val item = explanation.item
    val (code, text, position, approval) = explanation.code match
      case SchedulerService.Explanation.Code.Started(found) =>
        (
          SchedulerInfo.Code("running"),
          Words.said(s"started by the last pass: ${reason(found).shown}"),
          None,
          None
        )
      case SchedulerService.Explanation.Code.Waiting(found, at) =>
        val (code, text) = blocked(found)
        (code, text, Some(SchedulerInfo.Count.lift.rewrapped(at)), None)
      case SchedulerService.Explanation.Code.NotDue(at) =>
        (
          SchedulerInfo.Code("not-due"),
          Words.said(s"not due before ${at.shown} (a cooldown or a failed run's backoff)"),
          None,
          None
        )
      case SchedulerService.Explanation.Code.Paused(manager, state) =>
        (
          SchedulerInfo.Code("paused"),
          Words.said(s"its manager ${manager.shown} is ${state.wire.shown}: it starts nothing"),
          None,
          None
        )
      case SchedulerService.Explanation.Code.Held(found) =>
        (SchedulerInfo.Code("held"), Words.said(s"held: ${found.shown}"), None, None)
      case SchedulerService.Explanation.Code.Person(found) =>
        (
          SchedulerInfo.Code("person"),
          Words.said(
            s"waits for a person to decide ${found.fold("an approval")(id => s"approval #${id.shown}")}; it holds no place"
          ),
          None,
          found.map(SchedulerInfo.ApprovalId.lift.rewrapped(_))
        )
      case SchedulerService.Explanation.Code.Running(state) =>
        (
          SchedulerInfo.Code("running"),
          Words.said(state.fold("its run is being evaluated")(found => s"its run is ${found.wire.shown}")),
          None,
          None
        )
      case SchedulerService.Explanation.Code.Settled(status, outcome) =>
        (
          SchedulerInfo.Code("settled"),
          Words.said(s"settled: ${outcome.fold(status.wire.shown)(_.shown)}"),
          None,
          None
        )
      case SchedulerService.Explanation.Code.Unseen =>
        (SchedulerInfo.Code("unseen"), SchedulerInfo.Text("not looked at yet: the next pass decides it"), None, None)
    SchedulerInfo.Why(
      item = SchedulerInfo.ItemId.lift.rewrapped(item.id),
      manager = SchedulerInfo.Manager.lift.rewrapped(item.manager),
      kind = SchedulerInfo.Kind.lift.rewrapped(item.kind),
      target = SchedulerInfo.Target.lift.rewrapped(item.target),
      status = SchedulerInfo.Text.lift.rewrapped(item.status.wire),
      code = code,
      why = text,
      position = position,
      approval = approval
    )

  def stall(code: Stalls.Code): (SchedulerInfo.Code, SchedulerInfo.Text) = code match
    case Stalls.Code.Person(waiting) =>
      (SchedulerInfo.Code("person"), Words.said(s"${waiting.shown} item(s) wait for a person's decision"))
    case Stalls.Code.Draining         => (SchedulerInfo.Code("draining"), SchedulerInfo.Text("the autopilot drains"))
    case Stalls.Code.Paused(managers) =>
      (SchedulerInfo.Code("paused"), Words.said(s"paused: ${managers.map(_.shown).mkString(", ")}"))
    case Stalls.Code.Waiting(why)  => blocked(why)
    case Stalls.Code.Failed(items) =>
      (SchedulerInfo.Code("failed"), Words.said(s"${items.shown} item(s) failed or stopped; nothing is open"))
    case Stalls.Code.NoWork => (SchedulerInfo.Code("idle"), SchedulerInfo.Text("nothing is queued for it"))

  def unblock(action: Stalls.Unblock): SchedulerInfo.Action = action match
    case Stalls.Unblock.Decide  => SchedulerInfo.Action("decide its open approvals: histmersion agent approvals")
    case Stalls.Unblock.Undrain => SchedulerInfo.Action("lift the drain: histmersion agent autopilot mode working")
    case Stalls.Unblock.Resume  => SchedulerInfo.Action("resume its managers: histmersion agent manager <id> resume")
    case Stalls.Unblock.RaiseBudget => SchedulerInfo.Action("raise the budget: agents.budgets")
    case Stalls.Unblock.FreeModel   => SchedulerInfo.Action("free a model for the role: histmersion agent doctor")
    case Stalls.Unblock.ApprovePlan => SchedulerInfo.Action("approve its plan or filter: histmersion agent approvals")
    case Stalls.Unblock.FinishArticles => SchedulerInfo.Action("let its articles finish their review")
    case Stalls.Unblock.FinishGoals    =>
      SchedulerInfo.Action("finish planned goals first: agents.autopilot.max-unfinished-goals")
    case Stalls.Unblock.WaitForPlace  => SchedulerInfo.Action("wait for a place: histmersion agent scheduler")
    case Stalls.Unblock.WaitForWriter => SchedulerInfo.Action("wait for the other writer of the target to finish")
    case Stalls.Unblock.Retry   => SchedulerInfo.Action("reopen the failed items: histmersion agent manager <id> item")
    case Stalls.Unblock.AddWork => SchedulerInfo.Action("enqueue work: histmersion agent enqueue")

  private def stalls(report: Stalls.Report): SchedulerInfo.Stalls =
    val listed = report.stalls.map { found =>
      val (code, text) = stall(found.code)
      SchedulerInfo.Stall(
        goal = WireGoal.Slug.lift.rewrapped(found.goal),
        idleDays = SchedulerInfo.Days.lift.rewrapped(found.idle),
        code = code,
        why = text,
        unblock = unblock(found.unblock)
      )
    }
    SchedulerInfo.Stalls(
      days = SchedulerInfo.Days.lift.rewrapped(report.days),
      at = Words.said(report.at.shown),
      stalls = listed,
      byReason = SchedulerInfo.Stalls.counted(listed)
    )

  private def scheduled(schedule: Schedule): ScheduleInfo =
    ScheduleInfo(
      at = Moments.at(schedule.at),
      mode = Words.said(if schedule.mode == SchedulerService.Mode.Live then "live" else "dry"),
      lastPass = schedule.lastPass.map(Moments.at),
      lastPassSeconds = schedule.lastPass.map(time => Moments.age(time = time, now = schedule.at)),
      goals = schedule.goals.map(row =>
        ScheduleInfo.Row(
          goal = row.goal.map(WireGoal.Slug.lift.rewrapped(_)),
          next = row.next.map(Moments.at),
          due = Flags.of(row.firings.exists(_.next == Schedule.Next.Due)),
          firings = row.firings.map(firing =>
            val (state, next) = firing.next match
              case Schedule.Next.Due        => ("due", None)
              case Schedule.Next.At(time)   => ("at", Some(Moments.at(time)))
              case Schedule.Next.Never      => ("never", None)
              case Schedule.Next.Off(state) => (state.wire.shown, None)
            ScheduleInfo.Firing(
              manager = SchedulerInfo.Manager.lift.rewrapped(firing.manager),
              cron = SchedulerInfo.Text.lift.carried(firing.cron),
              state = SchedulerInfo.Code.lift.carried(Words.said(state)),
              next = next
            )
          ),
          started = Counts.shown(row.started.size),
          waiting = row.waiting.map { waiting =>
            val (code, text) = blocked(waiting.why)
            ScheduleInfo.Wait(
              item = SchedulerInfo.ItemId.lift.rewrapped(waiting.item),
              manager = SchedulerInfo.Manager.lift.rewrapped(waiting.manager),
              target = SchedulerInfo.Target.lift.rewrapped(waiting.target),
              code = code,
              why = text,
              position = SchedulerInfo.Count.lift.rewrapped(waiting.position)
            )
          },
          holds = row.holds.map { why =>
            val (code, text) = blocked(why)
            ScheduleInfo.Hold(code, text)
          },
          notDueUntil = row.notDueUntil.map(Moments.at)
        )
      )
    )

  private def focused(placed: GoalFocus.Placed, facts: Map[Goal.Slug, GoalFocus.Facts]): SchedulerInfo.Focused =
    val found = facts.get(placed.goal)
    val why = placed.why match
      case GoalFocus.Why.Pinned               => SchedulerInfo.Text("pinned")
      case GoalFocus.Why.Kept(stage)          => Words.said(s"kept: ${stage.wire.shown}")
      case GoalFocus.Why.Displaced(stage, by) =>
        Words.said(s"${stage.wire.shown}: took the place of ${by.shown}")
      case GoalFocus.Why.Chosen(stage)    => Words.said(s"chosen: ${stage.wire.shown}")
      case GoalFocus.Why.Full(stage, max) =>
        Words.said(s"${stage.wire.shown}: the ${max.shown} places are taken")
    SchedulerInfo.Focused(
      goal = WireGoal.Slug.lift.rewrapped(placed.goal),
      stage = SchedulerInfo.Code.lift.rewrapped(placed.stage.wire),
      why = why,
      pinned = Flags.of(found.exists(_.pin == GoalFocus.Pin.Pinned)),
      priority = found.fold(SchedulerInfo.Level(0))(fact => SchedulerInfo.Level.lift.rewrapped(fact.priority))
    )

  private object Words extends Newtype[String, Pure]:
    private[SchedulerControllers] def strategy(asked: SchedulerInfo.Strategy): String =
      unwrap(lift.carried(asked)).trim.toLowerCase(Locale.ROOT)
    private[SchedulerControllers] def wire(asked: SchedulerInfo.Strategy): Ranking.Strategy.Wire =
      Ranking.Strategy.Wire.lift.carried(carry(strategy(asked)))
    private[SchedulerControllers] def action(asked: SchedulerInfo.Action): String =
      unwrap(lift.carried(asked)).trim.toLowerCase(Locale.ROOT)
    private[SchedulerControllers] def trimmed(ref: SchedulerInfo.Ref): SchedulerInfo.Ref =
      SchedulerInfo.Ref.lift.carried(carry(unwrap(lift.carried(ref)).trim))
    private[SchedulerControllers] def number(ref: SchedulerInfo.Ref): Option[Manager.Item.Id] =
      unwrap(lift.carried(ref)).trim.stripPrefix("#").toLongOption.map(Ids.of)
    private[SchedulerControllers] def count(limit: SchedulerInfo.Count): Int = Counts.of(limit)
    private[SchedulerControllers] def said(raw: String): SchedulerInfo.Text =
      SchedulerInfo.Text.lift.carried(carry(raw))

  private object Flags extends Newtype[Boolean, Pure]:
    private[SchedulerControllers] def of(raw: Boolean): SchedulerInfo.Flag = SchedulerInfo.Flag.lift.carried(carry(raw))

  private object Ids extends Newtype[Long, Pure]:
    private[SchedulerControllers] def of(raw: Long): Manager.Item.Id = Manager.Item.Id.lift.carried(carry(raw))

  private object Counts extends Newtype[Int, Pure]:
    private[SchedulerControllers] def of(count: SchedulerInfo.Count): Int = unwrap(lift.carried(count))
    private[SchedulerControllers] def shown(count: Int): SchedulerInfo.Count =
      SchedulerInfo.Count.lift.carried(carry(count))

  private object Moments extends Newtype[Instant, Pure]:
    private[SchedulerControllers] def at(time: Manager.Time): SchedulerInfo.At = SchedulerInfo.At.lift.carried(time)
    private[SchedulerControllers] def age(time: Manager.Time, now: Manager.Time): SchedulerInfo.Seconds =
      Seconds.of(Duration.between(unwrap(lift.carried(time)), unwrap(lift.carried(now))).getSeconds.max(0L))

  private object Seconds extends Newtype[Long, Pure]:
    private[SchedulerControllers] def of(seconds: Long): SchedulerInfo.Seconds =
      SchedulerInfo.Seconds.lift.carried(carry(seconds))
