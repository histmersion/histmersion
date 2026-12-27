package com.histmersion
package domain.automation.scheduler

import domain.automation.agents.{RunService, RunState}
import domain.automation.focus.{FocusService, GoalFocus}
import domain.automation.managers.{Manager, SettledItems}
import domain.automation.models.{Admissions, Price}
import domain.automation.subjects.Goal
import domain.automation.workflows.{ManagerKindDefinition, ObjectiveProgress}
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

final case class Snapshot(
    at: Manager.Time,
    candidates: Vector[Snapshot.Candidate],
    occupied: Pass.Places,
    managerBusy: Map[Manager.Id, Pass.Places],
    managerCaps: Map[Manager.Id, Pass.Places],
    recent: Vector[ManagerKindDefinition.JobType.Wire],
    drain: Pass.Drain,
    goals: Vector[Snapshot.GoalState],
    poolCaps: Map[Pass.Pool, Pass.Places],
    poolBusy: Map[Pass.Pool, Pass.Places]
) derives CanEqual

object Snapshot:
  final case class Candidate(
      item: Manager.Item,
      manager: Manager,
      job: ManagerKindDefinition.JobType,
      pool: Option[Pass.Pool],
      goal: Option[Goal.Slug],
      goalPriority: Ranking.Level,
      goalCreated: Option[Manager.Time],
      pin: Ranking.Pin,
      gathering: Ranking.Gathering,
      blocked: Option[Pass.Why]
  ) derives CanEqual:
    def entry: Ranking.Entry =
      Ranking.Entry(
        item = item.id,
        goal = goal,
        goalPriority = goalPriority,
        goalCreated = goalCreated,
        pin = pin,
        job = job,
        itemPriority = item.priority,
        waitingSince = item.created,
        gathering = gathering
      )

    def candidate: Pass.Candidate =
      Pass.Candidate(item.id, manager.id, pool.getOrElse(Pass.Pool.lift.rewrapped(job.wire)), blocked)

  final case class GoalState(
      goal: Goal.Slug,
      created: Manager.Time,
      lastProgress: Option[Manager.Time],
      paused: Vector[Manager.Id],
      waitingPerson: Count,
      failed: Count,
      open: Count,
      running: Count
  ) derives CanEqual

  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    def none: Count = Count(0)
    def size(of: Iterable[?]): Count = carry(of.size)
    def plus(own: Count, settled: Option[SettledItems.Count]): Count =
      carry(unwrap(own) + settled.fold(0)(SettledItems.Count.counted))
    private[scheduler] def counted(count: Count): Int = unwrap(count)

  final case class GoalRecord(goal: Goal.Slug, created: Manager.Time) derives CanEqual

  final case class Limits(managerRuns: Pass.Places, minSources: ObjectiveProgress.Count, shareWindow: Ranking.Slots)
      derives CanEqual

  final case class Read(
      managers: Vector[Manager],
      items: Vector[Manager.Item],
      runs: Vector[RunService.Record],
      kinds: Vector[ManagerKindDefinition],
      focus: FocusService.State,
      goals: Vector[GoalRecord],
      facts: Map[Goal.Slug, ObjectiveProgress.Facts],
      drain: Pass.Drain,
      standing: Standing = Standing.open,
      settled: SettledItems = SettledItems.none
  )

  final case class Work(manager: Manager.Id, item: ManagerKindDefinition.Item) derives CanEqual

  final case class Standing(
      budget: Budget,
      spentToday: Map[Manager.Id, Price.Usd],
      dailyCap: Option[Manager.Config.Usd],
      starved: Set[Work],
      pools: Map[Work, Pass.Pool],
      poolCaps: Map[Pass.Pool, Pass.Places],
      poolBusy: Map[Pass.Pool, Pass.Places]
  ) derives CanEqual

  enum Budget derives CanEqual:
    case Open, Reached

  object Standing:
    def open: Standing = Standing(
      budget = Budget.Open,
      spentToday = Map.empty,
      dailyCap = None,
      starved = Set.empty,
      pools = Map.empty,
      poolCaps = Map.empty,
      poolBusy = Map.empty
    )

  private def spendBlock(
      manager: Manager,
      kind: ManagerKindDefinition.ItemKind,
      standing: Standing
  ): Option[Pass.Why] =
    val work = Work(manager.id, kind.name)
    if kind.model == ManagerKindDefinition.ItemKind.Model.NoModel then None
    else if standing.budget == Budget.Reached then Some(Pass.Why.Budget)
    else if manager.config.dailyUsd
        .orElse(standing.dailyCap)
        .exists(cap =>
          Price.Usd.reach(
            spent = standing.spentToday.getOrElse(manager.id, Price.Usd.none),
            cap = Manager.Config.Usd.price(cap)
          ) == Admissions.Reach.Reached
        )
    then Some(Pass.Why.Budget)
    else Option.when(standing.starved.contains(work))(Pass.Why.Starved)

  def of(read: Read, limits: Limits, at: Manager.Time): Snapshot =
    val itemKinds = read.kinds
      .flatMap(_.items)
      .filter(_.work != ManagerKindDefinition.Work.Runless)
      .map(kind => kind.name -> kind)
      .toMap
    val jobs = itemKinds.map((name, kind) => name -> kind.job)
    val byId = read.managers.map(manager => manager.id -> manager).toMap
    val created = read.goals.map(goal => goal.goal -> goal.created).toMap
    val rows = read.focus.rows.map(row => row.goal -> row).toMap
    val writing = read.items
      .filter(_.status == Manager.Item.Status.Active)
      .groupMap(_.target)(_.id)
    val candidates = read.items
      .filter(item =>
        Manager.Item.Status.dispatchable(
          item.status,
          due = item.notBefore.forall(notBefore => Manager.Time.due(time = notBefore, now = at)),
          managerActive = byId.get(item.manager).exists(_.state == Manager.State.Active),
          held = item.hold.isDefined
        )
      )
      .flatMap(item =>
        for
          manager <- byId.get(item.manager)
          kind <- itemKinds.get(item.kind)
        yield
          val row = manager.goal.flatMap(rows.get)
          Candidate(
            item = item,
            manager = manager,
            job = kind.job,
            pool = read.standing.pools.get(Work(manager.id, kind.name)),
            goal = manager.goal,
            goalPriority = row.fold(Ranking.Level.none)(found => Ranking.Level.lift.rewrapped(found.priority)),
            goalCreated = manager.goal.flatMap(created.get),
            pin = row.filter(_.pin == GoalFocus.Pin.Pinned).fold(Ranking.Pin.Unpinned)(_ => Ranking.Pin.Pinned),
            gathering = manager.goal
              .flatMap(read.facts.get)
              .filter(facts => gathering(facts, limits.minSources))
              .fold(Ranking.Gathering.Gathered)(_ => Ranking.Gathering.Gathering),
            blocked = Option
              .when(writing.get(item.target).exists(_.exists(_ != item.id)))(Pass.Why.Busy)
              .orElse(spendBlock(manager, kind, read.standing))
          )
      )
      .sortBy(candidate => Ids.of(candidate.item.id))
    val active = read.items.filter(_.status == Manager.Item.Status.Active)
    val recent = (read.items ++ read.settled.recent)
      .filter(item => item.run.isDefined && jobs.contains(item.kind))
      .sorted(using SettledItems.recentFirst)
      .take(Ranking.Slots.counted(limits.shareWindow))
      .flatMap(item => jobs.get(item.kind).map(_.wire))
    Snapshot(
      at = at,
      candidates = candidates,
      occupied = Places.of(read.runs.count(run => run.state == RunState.Queued || run.state == RunState.Running)),
      managerBusy = active.groupMapReduce(_.manager)(_ => 1)(_ + _).map((id, n) => id -> Places.of(n)),
      managerCaps = read.managers
        .map(manager =>
          manager.id -> manager.config.maxRuns.fold(limits.managerRuns)(count => Pass.Places.lift.rewrapped(count))
        )
        .toMap,
      recent = recent,
      drain = read.drain,
      goals = goalStates(read, byId),
      poolCaps = read.standing.poolCaps,
      poolBusy = read.standing.poolBusy
    )

  private def gathering(facts: ObjectiveProgress.Facts, minSources: ObjectiveProgress.Count): Boolean =
    facts.articles == ObjectiveProgress.Count.none && facts.compileOpen == ObjectiveProgress.Count.none &&
      ObjectiveProgress.Count.fewer(count = facts.sources, than = minSources)

  private def goalStates(read: Read, byId: Map[Manager.Id, Manager]): Vector[GoalState] =
    val goalOf = (item: Manager.Item) => byId.get(item.manager).flatMap(_.goal)
    val items = read.items.groupBy(goalOf)
    read.goals
      .sortBy(goal => Slugs.of(goal.goal))
      .map { goal =>
        val own = items.getOrElse(Some(goal.goal), Vector.empty)
        val settled = read.settled.goals.get(goal.goal)
        GoalState(
          goal = goal.goal,
          created = goal.created,
          lastProgress = (own
            .filter(item => item.status == Manager.Item.Status.Done || item.status == Manager.Item.Status.Active)
            .map(_.updated) ++ settled.flatMap(_.lastDone)).maxOption,
          paused = read.managers
            .filter(manager => manager.goal.contains(goal.goal) && manager.state != Manager.State.Active)
            .map(_.id)
            .sortBy(Managers.of),
          waitingPerson = Count.plus(
            Count.size(own.filter(SettledItems.waitingPerson)),
            settled.map(_.waiting)
          ),
          failed = Count.plus(Count.size(own.filter(item => SettledItems.failing(item.status))), settled.map(_.failed)),
          open = Count.size(
            own.filter(item =>
              item.status == Manager.Item.Status.Pending || item.status == Manager.Item.Status.Held ||
                item.status == Manager.Item.Status.Active
            )
          ),
          running = Count.size(own.filter(_.status == Manager.Item.Status.Active))
        )
      }

  private object Places extends Newtype[Int, Pure]:
    private[Snapshot] def of(count: Int): Pass.Places = Pass.Places.lift.rewrapped(carry(count))

  private object Ids extends Newtype[Long, Pure]:
    private[Snapshot] def of(item: Manager.Item.Id): Long = unwrap(lift.carried(item))

  private object Slugs extends Newtype[String, Pure]:
    private[Snapshot] def of(goal: Goal.Slug): String = unwrap(lift.carried(goal))

  private object Managers extends Newtype[String, Pure]:
    private[Snapshot] def of(id: Manager.Id): String = unwrap(lift.carried(id))
