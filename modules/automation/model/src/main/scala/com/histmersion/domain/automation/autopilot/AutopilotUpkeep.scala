package com.histmersion
package domain.automation.autopilot

import domain.automation.goals.{GoalRecordService, GoalService, StoredGoal}
import domain.automation.managers.{Cron, Manager, ManagerService}
import domain.automation.subjects.Goal
import domain.automation.workflows.{Housework, ManagerKindDefinition, ObjectiveProgress}
import domain.kernel.creator.Creator
import domain.kernel.problem.Problems
import kernel.Newtype
import util.runtime.Live

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

final class AutopilotUpkeep(
    managers: ManagerService,
    goals: GoalService,
    records: GoalRecordService,
    objectives: Vector[ObjectiveProgress],
    autopilot: AutopilotService,
    settings: Live[AutopilotUpkeep.Settings]
) extends Housework:
  import AutopilotUpkeep.*

  private given Creator = AutopilotUpkeep.creator

  def name: Housework.Name = Housework.Name("autopilot-ensure")
  def cadence: Housework.Cadence = Housework.Cadence.Stamped(AutopilotService.Cadence.Ensure)

  def due(facts: Housework.Facts): Housework.Due =
    if facts.switch == AutopilotService.Switch.Off || facts.drainage != AutoDecisions.Drainage.Working then
      Housework.Due.Later
    else
      AutopilotPolicy.dueEvery(
        facts.last.map(AutopilotPolicy.At.lift.rewrapped(_)),
        settings.current.ensureMinutes,
        AutopilotPolicy.At.lift.rewrapped(facts.now)
      ) match
        case AutopilotPolicy.Due.Now   => Housework.Due.Now
        case AutopilotPolicy.Due.Later => Housework.Due.Later

  def run(facts: Housework.Facts): Either[Problems, Housework.Done] =
    val now = AutopilotPolicy.At.lift.rewrapped(facts.now)
    val read = settings.current
    for
      record <- autopilot.current
      state <- goals.snapshot
      listed <- managers.listed
      rows <- managerRows(listed)
      steps = AutopilotPolicy.ensure(goalRows(state), rows, record.paused.toSet, read.policy)
      _ <- AutopilotUpkeep.each(steps)(applied)
      progress <- ObjectiveProgress.gathered(objectives, state.goals.map(_.goal.slug).toSet)
      after <- managers.listed
      advances = state.goals.flatMap(goal =>
        AutopilotPolicy.advance(goalFacts(state, goal, after, progress)).map(goal.goal.slug -> _)
      )
      _ <- AutopilotUpkeep.each(advances)((slug, advance) => advanced(slug, advance))
      proposals <- nextArticles(state, after, progress, now, read.nextArticleHours)
    yield Housework.Done.Written(Words.done(steps = steps.size, advanced = advances.size, proposed = proposals))

  private def goalRows(state: GoalService.State): Vector[AutopilotPolicy.GoalRow] =
    state.goals.map(goal =>
      AutopilotPolicy.GoalRow(
        goal.goal.slug,
        goal.goal.status,
        if goal.planApprovedAt.nonEmpty then AutopilotPolicy.Plan.Planned else AutopilotPolicy.Plan.Needed
      )
    )

  private def managerRows(listed: Vector[Manager]): Either[Problems, Vector[AutopilotPolicy.ManagerRow]] =
    listed.foldLeft[Either[Problems, Vector[AutopilotPolicy.ManagerRow]]](Right(Vector.empty))((done, manager) =>
      for
        rows <- done
        planned <- manager.goal.fold[Either[Problems, Option[Manager.Item]]](Right(None))(goal =>
          managers.itemFor(Manager.Item.Key(manager.id, planGoal, Manager.Item.Target.lift.carried(goal)))
        )
      yield rows :+ AutopilotPolicy.ManagerRow(
        manager.id,
        manager.kind,
        manager.goal,
        manager.state,
        manager.cron,
        manager.config.autoIngest.map(flag =>
          if flag == Manager.Config.Flag(literal = true) then AutopilotPolicy.Ingest.Automatic
          else AutopilotPolicy.Ingest.Manual
        ),
        if planned.nonEmpty then AutopilotPolicy.PlanItem.Added else AutopilotPolicy.PlanItem.Missing,
        manager.config.extendMinNew.map(AutopilotPolicy.Count.lift.rewrapped(_))
      )
    )

  private def applied(step: AutopilotPolicy.Step): Either[Problems, Unit] =
    step match
      case AutopilotPolicy.Step.CreateSeed(goal, cron, plan) =>
        for
          created <- managers.ensure(created(AutopilotPolicy.seedOf(goal), AutopilotPolicy.seedKind, goal, cron))
          _ <-
            if plan == AutopilotPolicy.Plan.Needed then planned(created.id, goal)
            else Right(())
        yield ()
      case AutopilotPolicy.Step.CreateWatch(goal, cron, perDay) =>
        managers
          .ensure(
            created(AutopilotPolicy.watchOf(goal), AutopilotPolicy.watchKind, goal, cron)
              .modify(_.config)
              .setTo(ingesting(Manager.Config.empty, perDay))
          )
          .map(_ => ())
      case AutopilotPolicy.Step.Resume(id) =>
        managers
          .moved(
            id,
            expected = Manager.State.Paused,
            to = Manager.State.Active,
            pauseRuns = Manager.PauseRuns(literal = false)
          )
          .map(_ => ())
      case AutopilotPolicy.Step.SetCron(id, cron) =>
        managers.found(id).flatMap(manager => managers.configured(id, manager.config, Some(cron), None)).map(_ => ())
      case AutopilotPolicy.Step.AutoIngestOn(id, perDay) =>
        reconfigured(id)(config => ingesting(config, perDay))
      case AutopilotPolicy.Step.AddPlanItem(id, goal)   => planned(id, goal)
      case AutopilotPolicy.Step.ExtendMinNew(id, least) =>
        reconfigured(id)(_.modify(_.extendMinNew).setTo(Some(Manager.Config.Count.lift.rewrapped(least))))

  private def created(
      id: Manager.Id,
      kind: ManagerKindDefinition.Kind,
      goal: Goal.Slug,
      cron: Cron.Text
  ): ManagerService.Created =
    ManagerService.Created(
      id,
      kind,
      Some(goal),
      Manager.State.Active,
      Manager.PauseRuns(literal = false),
      Manager.Config.empty,
      Some(cron),
      None
    )

  private def ingesting(config: Manager.Config, perDay: AutopilotPolicy.Count): Manager.Config =
    config
      .modify(_.autoIngest)
      .setTo(Some(Manager.Config.Flag(literal = true)))
      .modify(_.autoIngestPerDay)
      .using(_.orElse(Some(Manager.Config.Count.lift.rewrapped(perDay))))

  private def reconfigured(id: Manager.Id)(change: Manager.Config => Manager.Config): Either[Problems, Unit] =
    managers
      .found(id)
      .flatMap(manager => managers.configured(id, change(manager.config), manager.cron, manager.nextTick))
      .map(_ => ())

  private def planned(id: Manager.Id, goal: Goal.Slug): Either[Problems, Unit] =
    added(id, planGoal, goal)

  private def added(id: Manager.Id, kind: ManagerKindDefinition.Item, goal: Goal.Slug): Either[Problems, Unit] =
    managers
      .add(
        Manager.Item.Added(
          Manager.Item.Key(id, kind, Manager.Item.Target.lift.carried(goal)),
          Manager.Item.Priority.none,
          None,
          Manager.Item.State.empty,
          Manager.Item.Origin.Selection
        )
      )
      .map(_ => ())

  private def goalFacts(
      state: GoalService.State,
      goal: StoredGoal,
      listed: Vector[Manager],
      progress: Map[Goal.Slug, ObjectiveProgress.Facts]
  ): AutopilotPolicy.GoalFacts =
    val facts = progress.getOrElse(goal.goal.slug, ObjectiveProgress.Facts.none)
    val seed = AutopilotPolicy.seedOf(goal.goal.slug)
    AutopilotPolicy.GoalFacts(
      goal = goal.goal.slug,
      status = goal.goal.status,
      managed =
        if listed.exists(manager => manager.id == seed && manager.state != Manager.State.Stopped) then
          AutopilotPolicy.Managed.Managed
        else AutopilotPolicy.Managed.Unmanaged,
      articles = AutopilotPolicy.Count.lift.rewrapped(facts.articles),
      compileOpen =
        if ObjectiveProgress.Count.fewer(count = facts.compileOpen, than = ObjectiveProgress.Count(1)) then
          AutopilotPolicy.CompileOpen.Done
        else AutopilotPolicy.CompileOpen.Open,
      reviewed =
        if ObjectiveProgress.Count.fewer(count = facts.unreviewed, than = ObjectiveProgress.Count(1)) then
          AutopilotPolicy.Reviewed.Reviewed
        else AutopilotPolicy.Reviewed.Unreviewed,
      children = GoalService.State.children(state, goal).map(_.goal.status)
    )

  private def advanced(slug: Goal.Slug, advance: AutopilotPolicy.Advance): Either[Problems, Unit] =
    records
      .patch(
        slug,
        GoalRecordService.Patch(
          title = None,
          status = Some(advance.to),
          notes = None,
          tags = None,
          regions = None,
          start = None,
          end = None,
          parent = None,
          budget = None
        )
      )(using AutopilotUpkeep.creator)
      .map(_ => ())

  private def nextArticles(
      state: GoalService.State,
      listed: Vector[Manager],
      progress: Map[Goal.Slug, ObjectiveProgress.Facts],
      now: AutopilotPolicy.At,
      cooldown: AutopilotPolicy.Hours
  ): Either[Problems, Int] =
    state.goals.foldLeft[Either[Problems, Int]](Right(0))((done, goal) =>
      done.flatMap { count =>
        val slug = goal.goal.slug
        val seed = AutopilotPolicy.seedOf(slug)
        val facts = progress.getOrElse(slug, ObjectiveProgress.Facts.none)
        managers.itemFor(Manager.Item.Key(seed, propose, Manager.Item.Target.lift.carried(slug))).flatMap { last =>
          val next = AutopilotPolicy.nextArticle(
            AutopilotPolicy.NextFacts(
              status = goal.goal.status,
              articles = AutopilotPolicy.Count.lift.rewrapped(facts.articles),
              unreviewed = AutopilotPolicy.Count.lift.rewrapped(facts.unreviewed),
              compileOpen = AutopilotPolicy.Count.lift.rewrapped(facts.compileOpen),
              seed = listed.find(_.id == seed).map(_.state),
              proposal = last.map(_.status),
              proposalSettled = last
                .filter(item => Manager.Item.Status.settled(item.status))
                .map(item => AutopilotPolicy.At.lift.rewrapped(item.updated))
            ),
            now,
            cooldown
          )
          next match
            case AutopilotPolicy.Next.Propose(_) => added(seed, propose, slug).map(_ => count + 1)
            case AutopilotPolicy.Next.Wait(_)    => Right(count)
        }
      }
    )

object AutopilotUpkeep:
  final case class Settings(
      ensureMinutes: AutopilotPolicy.Minutes,
      policy: AutopilotPolicy.Settings,
      nextArticleHours: AutopilotPolicy.Hours
  ) derives CanEqual

  def planGoal: ManagerKindDefinition.Item = ManagerKindDefinition.Item("plan-goal")
  def propose: ManagerKindDefinition.Item = ManagerKindDefinition.Item("propose-articles")

  def creator: Creator = Creator.Automated(
    Creator.Part.Known(Creator.Plugin("engine")),
    Creator.Part.Known(Creator.Workflow("autopilot")),
    Creator.Part.Known(Creator.Agent.Code),
    Creator.Part.Known(Creator.Surface.Internal)
  )

  private def each[A](values: Vector[A])(write: A => Either[Problems, Unit]): Either[Problems, Unit] =
    values.foldLeft[Either[Problems, Unit]](Right(()))((done, value) => done.flatMap(_ => write(value)))

  private object Words extends Newtype[String, Pure]:
    private[AutopilotUpkeep] def done(steps: Int, advanced: Int, proposed: Int): Housework.Note =
      Housework.Note.lift.carried(
        carry(s"autopilot: $steps manager step(s), $advanced goal(s) advanced, $proposed next proposal(s)")
      )
