package com.histmersion
package domain.research.workflows

import domain.automation.agents.{OutputComparison, RunOptions, StepJournal}
import domain.automation.approvals.{ApprovalService, DecisionState}
import domain.automation.autopilot.{AutopilotGoals, AutopilotPolicy}
import domain.automation.goals.{GoalPlanning, GoalService, StoredGoal}
import domain.automation.managers.{Cron, Manager, Supervisor}
import domain.automation.subjects.{Approval, Goal, Proposal}
import domain.automation.workflows.{Flow, ManagerKindDefinition, WorkflowDefinition}
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.principal.SystemRole
import domain.kernel.problem.{Outcome, Problem, Problems}
import domain.research.articles.{Article, ArticleService, Slug}
import kernel.Newtype
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import scala.annotation.tailrec

final class SeedManagerKind(
    articles: ArticleService,
    goals: GoalService,
    approvals: ApprovalService,
    proposals: ApprovalService.Proposals,
    journal: StepJournal,
    compiled: CompileArticle.Codecs,
    specs: SeedManagerKind.Specs,
    options: RunOptions.Writer,
    settings: SeedManagerKind.Settings
) extends ManagerKindDefinition:
  def kind: ManagerKindDefinition.Kind = PlannedCompiles.seed
  def creator: Creator = ReviewManagerKind.creator(Creator.Workflow("seed-manager"))
  def actsAs: SystemRole = SystemRole.ResearchKinds
  def items: Vector[ManagerKindDefinition.ItemKind] = Vector(
    ReviewManagerKind.itemKind(
      SeedManagerKind.propose,
      ProposeArticles.definition,
      ManagerKindDefinition.JobType(
        ManagerKindDefinition.JobType.Wire("propose"),
        ManagerKindDefinition.JobType.Label("propose a research area's articles"),
        ManagerKindDefinition.JobType.Priority(5),
        ManagerKindDefinition.JobType.Weight(2)
      ),
      Vector.empty
    ),
    ReviewManagerKind.itemKind(
      PlannedCompiles.compile,
      CompileArticle.definition,
      ManagerKindDefinition.JobType(
        ManagerKindDefinition.JobType.Wire("compile"),
        ManagerKindDefinition.JobType.Label("compile an approved article"),
        ManagerKindDefinition.JobType.Priority(8),
        ManagerKindDefinition.JobType.Weight(3)
      ),
      Vector(Manager.Item.StateKey("spec"))
    ),
    ReviewManagerKind.itemKind(
      SeedManagerKind.planGoal,
      GoalPlanning.definition,
      ManagerKindDefinition.JobType(
        ManagerKindDefinition.JobType.Wire("goal-plan"),
        ManagerKindDefinition.JobType.Label("plan a goal"),
        ManagerKindDefinition.JobType.Priority(4),
        ManagerKindDefinition.JobType.Weight(2)
      ),
      Vector.empty
    )
  )
  def cron: Option[Cron.Text] = None
  def defaults: Manager.Config = Manager.Config.empty
    .modify(_.maxRuns)
    .setTo(Some(settings.maxRuns))
    .modify(_.minSources)
    .setTo(Some(settings.minSources))
    .modify(_.maxArticles)
    .setTo(Some(settings.maxArticles))
  def settingsKeys: Vector[ManagerKindDefinition.SettingKey] = Vector(
    ManagerKindDefinition.SettingKey("maxRuns"),
    ManagerKindDefinition.SettingKey("maxFailures"),
    ManagerKindDefinition.SettingKey("budgetUsd"),
    ManagerKindDefinition.SettingKey("models"),
    ManagerKindDefinition.SettingKey("minSources"),
    ManagerKindDefinition.SettingKey("maxArticles"),
    ManagerKindDefinition.SettingKey("dailyUsd"),
    ManagerKindDefinition.SettingKey("autoApprove")
  )

  def target(item: ManagerKindDefinition.Item, asked: Manager.Item.Target): Either[Problems, Manager.Item.Target] =
    if item == PlannedCompiles.compile then Left(NonEmptyVector.one(SeedManagerKind.Refused.FromPlansOnly))
    else
      goals.snapshot.flatMap(state =>
        GoalService.State
          .located(state, Goal.Slug.lift.carried(asked))
          .map(found => Manager.Item.Target.lift.carried(found.goal.slug))
          .toRight(NonEmptyVector.one(SeedManagerKind.Refused.NoGoal(asked)))
      )

  def expand(
      manager: Manager,
      item: ManagerKindDefinition.Item,
      asked: Vector[Manager.Item.Target],
      site: ManagerKindDefinition.Site
  ): Either[Problems, ManagerKindDefinition.Expansion] =
    val own = manager.goal.map(Manager.Item.Target.lift.carried(_))
    val targets = if asked.isEmpty then own.toVector else asked
    val (kept, others) = targets.partition(target => own.contains(target))
    Right(
      ManagerKindDefinition.Expansion(
        kept.map(target =>
          Manager.Item.Added(
            Manager.Item.Key(manager.id, item, target),
            Manager.Item.Priority.person,
            None,
            Manager.Item.State.empty,
            Manager.Item.Origin.Person
          )
        ),
        others.map(target => ManagerKindDefinition.Skipped(target, SeedManagerKind.Words.elsewhere(manager)))
      )
    )

  def added(manager: Manager, item: Manager.Item, site: ManagerKindDefinition.Site): Either[Problems, Unit] = Right(())

  def fire(manager: Manager, site: ManagerKindDefinition.Site): Either[Problems, Vector[Manager.Item.Added]] =
    Right(
      manager.goal.toVector.map(goal =>
        Manager.Item.Added(
          Manager.Item.Key(manager.id, SeedManagerKind.propose, Manager.Item.Target.lift.carried(goal)),
          Manager.Item.Priority.none,
          None,
          Manager.Item.State.empty,
          Manager.Item.Origin.Cron
        )
      )
    )

  def refill(manager: Manager, site: ManagerKindDefinition.Site): Either[Problems, Vector[Manager.Item.Added]] =
    Right(Vector.empty)

  def dispatch(
      manager: Manager,
      item: Manager.Item,
      site: ManagerKindDefinition.Site
  ): Either[Problems, ManagerKindDefinition.Dispatch] =
    val budget = manager.config.budgetUsd.map(Manager.Config.Usd.budget)
    if item.kind == PlannedCompiles.compile then
      specs.spec(item.state) match
        case None       => Right(SeedManagerKind.cancelled("no approved article to compile"))
        case Some(spec) =>
          taken(item.target).map {
            case true  => SeedManagerKind.cancelled("an article with this slug was created meanwhile")
            case false =>
              ManagerKindDefinition.Dispatch.Start(
                CompileArticle.definition.id,
                item.state,
                started(manager, CompileArticle.definition, SeedManagerKind.compiling(spec)),
                budget
              )
          }
    else
      goals.snapshot.map { state =>
        GoalService.State.located(state, Goal.Slug.lift.carried(item.target)) match
          case None                                            => SeedManagerKind.cancelled("the goal no longer exists")
          case Some(_) if item.kind == SeedManagerKind.propose =>
            ManagerKindDefinition.Dispatch.Start(
              ProposeArticles.definition.id,
              item.state,
              started(
                manager,
                ProposeArticles.definition,
                RunOptions.none
                  .modify(_.minSources)
                  .setTo(manager.config.minSources.map(RunOptions.Count.lift.carried(_)))
                  .modify(_.maxArticles)
                  .setTo(manager.config.maxArticles.map(RunOptions.Count.lift.carried(_)))
              ),
              budget
            )
          case Some(_)
              if AutopilotPolicy.goalPlans(
                unfinished = AutopilotGoals.unfinished(state),
                most = settings.maxUnfinishedGoals
              ) == AutopilotPolicy.GoalPlans.Wait =>
            SeedManagerKind.plansWait
          case Some(goal) =>
            val leaf =
              SeedManagerKind.Depth.reaches(depth = SeedManagerKind.depth(state, goal), limit = settings.maxGoalDepth)
            ManagerKindDefinition.Dispatch.Start(
              GoalPlanning.definition.id,
              item.state,
              started(
                manager,
                GoalPlanning.definition,
                if leaf then RunOptions.none.modify(_.subGoals).setTo(Some(RunOptions.Count(0))) else RunOptions.none
              ),
              budget
            )
      }

  private def started(manager: Manager, definition: WorkflowDefinition, chosen: RunOptions): RunJobs.Document =
    options.written(Supervisor.modelled(manager.config, definition.roles, chosen))

  def evaluate(
      manager: Manager,
      item: Manager.Item,
      settled: ManagerKindDefinition.Settled,
      site: ManagerKindDefinition.Site
  ): Either[Problems, ManagerKindDefinition.Verdict] =
    if item.kind == PlannedCompiles.compile then
      written(settled.run).flatMap {
        case Some(found) if found.written == CompileArticle.Wrote.Written =>
          Right(
            ManagerKindDefinition.Verdict
              .Finished(ReviewManagerPolicy.Said.outcome(s"compiled (${found.why})"), item.state)
          )
        case found =>
          decided(settled.run, Approval.Kind("article-publish")).map {
            case Some(record) if record.state == DecisionState.Rejected && SeedManagerKind.byAutopilot(record) =>
              ManagerKindDefinition.Verdict.Redo(ManagerKindDefinition.Note("draft rejected by the autopilot's checks"))
            case Some(_) | None =>
              ManagerKindDefinition.Verdict.Stop(
                ReviewManagerPolicy.Said.outcome(
                  found.fold("stopped: nothing compiled")(written => s"stopped: no article written — ${written.why}")
                ),
                None,
                item.state
              )
          }
      }
    else if item.kind == SeedManagerKind.propose then
      decided(settled.run, Approval.Kind("article-plan")).map {
        case None => ManagerKindDefinition.Verdict.Finished(Manager.Item.Outcome("no article proposed"), item.state)
        case Some(record) =>
          record.state match
            case DecisionState.Open =>
              ManagerKindDefinition.Verdict.Wait(
                record.id,
                ManagerKindDefinition.Note("its article plan waits for a decision")
              )
            case DecisionState.Approved =>
              ManagerKindDefinition.Verdict.Finished(Manager.Item.Outcome("its article plan was approved"), item.state)
            case DecisionState.Rejected | DecisionState.Failed =>
              ManagerKindDefinition.Verdict.Finished(
                Manager.Item.Outcome("its article plan was not approved"),
                item.state
              )
      }
    else
      decided(settled.run, Approval.Kind("goal-plan")).map {
        case None         => ManagerKindDefinition.Verdict.Finished(Manager.Item.Outcome("nothing planned"), item.state)
        case Some(record) =>
          ManagerKindDefinition.Verdict.Finished(
            ReviewManagerPolicy.Said.outcome(s"goal plan ${record.id} ${record.state.wire}"),
            item.state
          )
      }

  def afterDone(manager: Manager, item: Manager.Item, site: ManagerKindDefinition.Site): Either[Problems, Unit] =
    if item.kind == PlannedCompiles.compile then
      taken(item.target).flatMap {
        case false => Right(())
        case true  =>
          site
            .chain(
              Manager.Id.lift.rewrapped(ReviewManagerKind.kind),
              Manager.Item.Added(
                Manager.Item
                  .Key(Manager.Id.lift.rewrapped(ReviewManagerKind.kind), ReviewManagerPolicy.review, item.target),
                ReviewManagerKind.chained,
                None,
                Manager.Item.State.empty,
                Manager.Item.Origin.Chain
              )
            )
            .map(_ => ())
      }
    else if item.kind == SeedManagerKind.propose then
      item.run.fold[Either[Problems, Unit]](Right(()))(run =>
        approvals.forRun(ReviewManagerKind.Runs.agentRun(run)).flatMap { found =>
          val approved = found.filter(record =>
            record.proposed.kind == Approval.Kind("article-plan") && record.state == DecisionState.Approved
          )
          SeedManagerKind.all(approved)(record => planned(manager, record, site)).map(_ => ())
        }
      )
    else Right(())

  def marks(item: Manager.Item): Vector[ManagerKindDefinition.Mark] =
    if item.kind != PlannedCompiles.compile then Vector.empty
    else
      specs
        .spec(item.state)
        .toVector
        .map(spec =>
          ManagerKindDefinition
            .Mark(
              label = ManagerKindDefinition.Note("title"),
              text = ManagerKindDefinition.Note.lift.rewrapped(spec.title)
            )
        )

  private def planned(
      manager: Manager,
      record: ApprovalService.Record,
      site: ManagerKindDefinition.Site
  ): Either[Problems, Unit] =
    proposals.read(record).flatMap {
      case ApprovalService.Content.Subject(Proposal.Articles(plan)) =>
        SeedManagerKind
          .all(plan.articles)(article =>
            site.add(
              Manager.Item.Added(
                Manager.Item.Key(manager.id, PlannedCompiles.compile, Manager.Item.Target.lift.carried(article.slug)),
                Manager.Item.Priority.none,
                None,
                specs.planned(article),
                Manager.Item.Origin.Chain
              )
            )
          )
          .map(_ => ())
      case ApprovalService.Content.Subject(_) | ApprovalService.Content.Source(_) | ApprovalService.Content.Plan(_) =>
        Right(())
    }

  private def decided(run: Id[RunJobs.Row], kind: Approval.Kind): Either[Problems, Option[ApprovalService.Record]] =
    approvals
      .forRun(ReviewManagerKind.Runs.agentRun(run))
      .map(_.filter(_.proposed.kind == kind).sortBy(_.id).lastOption)

  private def written(run: Id[RunJobs.Row]): Either[Problems, Option[CompileArticle.Written]] =
    journal
      .attempts(run)
      .map(attempts =>
        OutputComparison
          .Run(run, OutputComparison.Label("compile"), attempts)
          .output(CompileArticle.Step.write, compiled.written)
      )

  private def taken(target: Manager.Item.Target): Either[Problems, Boolean] =
    Slug.stated(Slug.Asked.lift.carried(target)) match
      case Left(_)     => Right(false)
      case Right(slug) =>
        articles.load(slug).map(_.isDefined)

object SeedManagerKind:
  def propose: ManagerKindDefinition.Item = ManagerKindDefinition.Item("propose-articles")
  def planGoal: ManagerKindDefinition.Item = ManagerKindDefinition.Item("plan-goal")

  def flows: Vector[Flow] =
    val goalPlan = Flow.End.Decision(Approval.Kind("goal-plan"))
    val articlePlan = Flow.End.Decision(Approval.Kind("article-plan"))
    val review = Flow.End.Item(ReviewManagerPolicy.review)
    val inferFilter = Flow.End.Item(ReviewManagerPolicy.inferFilter)
    val compile = Flow.End.Item(PlannedCompiles.compile)
    Vector(
      Flow(from = Flow.End.Item(planGoal), to = goalPlan),
      Flow(from = goalPlan, to = Flow.End.Item(propose)),
      Flow(from = Flow.End.Item(propose), to = articlePlan),
      Flow(from = articlePlan, to = compile),
      Flow(from = compile, to = review),
      Flow(from = review, to = Flow.End.Decision(Approval.Kind("article-publish"))),
      Flow(from = review, to = inferFilter),
      Flow(from = inferFilter, to = Flow.End.Decision(Approval.Kind("article-filter"))),
      Flow(from = Flow.End.Item(ReviewManagerPolicy.extend), to = Flow.End.Item(propose))
    )

  def sites: Vector[Flow.Sited] = Vector(
    Flow.Sited(Flow.End.Item(planGoal), Flow.Building.Drafting),
    Flow.Sited(Flow.End.Item(propose), Flow.Building.Board),
    Flow.Sited(Flow.End.Item(PlannedCompiles.compile), Flow.Building.Writer),
    Flow.Sited(Flow.End.Item(ReviewManagerPolicy.review), Flow.Building.Magnifier),
    Flow.Sited(Flow.End.Item(ReviewManagerPolicy.extend), Flow.Building.Writer)
  )

  final case class Settings(
      maxRuns: Manager.Config.Count,
      minSources: Manager.Config.Count,
      maxArticles: Manager.Config.Count,
      maxGoalDepth: Depth,
      maxUnfinishedGoals: AutopilotPolicy.Count
  ) derives CanEqual

  type Depth = Depth.T
  object Depth extends Newtype[Int, Pure]:
    private[workflows] def reaches(depth: Depth, limit: Depth): Boolean = unwrap(depth) >= unwrap(limit)
    private[SeedManagerKind] def of(count: Int): Depth = carry(count)

  final case class Compile(title: Article.Title, kind: Option[Article.Kind.Word], filter: Option[Article.Filter])
      derives CanEqual

  trait Specs:
    def spec(state: Manager.Item.State): Option[Compile]
    def planned(article: Proposal.Article): Manager.Item.State

  enum Refused extends Problem derives CanEqual:
    case FromPlansOnly
    case NoGoal(target: Manager.Item.Target)
    def outcome: Outcome = this match
      case FromPlansOnly => Outcome.Usage
      case NoGoal(_)     => Outcome.NotFound

  def depth(state: GoalService.State, goal: StoredGoal): Depth =
    @tailrec def loop(current: StoredGoal, seen: Set[Goal.Slug], depth: Int): Int =
      GoalService.State.parent(state, current).flatMap(GoalService.State.located(state, _)) match
        case Some(parent) if !seen.contains(parent.goal.slug) => loop(parent, seen + parent.goal.slug, depth + 1)
        case Some(_) | None                                   => depth
    Depth.of(loop(goal, Set(goal.goal.slug), 0))

  def plansWait: ManagerKindDefinition.Dispatch =
    ManagerKindDefinition.Dispatch.Wait(
      ManagerKindDefinition.Note("goal plans wait: more goals with an approved plan are unfinished than allowed")
    )

  def compiling(spec: Compile): RunOptions =
    RunOptions.none
      .modify(_.title)
      .setTo(Some(RunOptions.Text.lift.carried(spec.title)))
      .modify(_.kind)
      .setTo(spec.kind.map(RunOptions.Text.lift.carried(_)))
      .modify(_.query)
      .setTo(spec.filter.flatMap(_.query).map(RunOptions.Text.lift.carried(_)))
      .modify(_.topics)
      .setTo(spec.filter.map(_.topics.map(RunOptions.Text.lift.carried(_))).filter(_.nonEmpty))
      .modify(_.tags)
      .setTo(spec.filter.map(_.tags.map(RunOptions.Text.lift.carried(_))).filter(_.nonEmpty))
      .modify(_.chainReview)
      .setTo(Some(RunOptions.Switch.Off))

  private def byAutopilot(record: ApprovalService.Record): Boolean = record.note.exists(Notes.byAutopilot)

  private object Notes extends Newtype[String, Pure]:
    private[SeedManagerKind] def byAutopilot(note: ApprovalService.Note): Boolean =
      unwrap(lift.carried(note)).startsWith("autopilot:")

  private def cancelled(why: String): ManagerKindDefinition.Dispatch =
    ManagerKindDefinition.Dispatch.Settle(Manager.Item.Status.Cancelled, ReviewManagerPolicy.Said.outcome(why))

  private[SeedManagerKind] object Words:
    def elsewhere(manager: Manager): ManagerKindDefinition.Note =
      ReviewManagerPolicy.Said.note(s"manager ${manager.id} plans the articles of its own goal only")

  private def all[A, B](values: Vector[A])(step: A => Either[Problems, B]): Either[Problems, Vector[B]] =
    values.foldLeft[Either[Problems, Vector[B]]](Right(Vector.empty))((done, value) =>
      for
        kept <- done
        next <- step(value)
      yield kept :+ next
    )
