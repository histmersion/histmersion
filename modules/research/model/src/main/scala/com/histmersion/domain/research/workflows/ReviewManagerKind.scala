package com.histmersion
package domain.research.workflows

import domain.automation.agents.{OutputComparison, RunOptions, StepJournal}
import domain.automation.approvals.{ApprovalService, DecisionState}
import domain.automation.goals.GoalService
import domain.automation.managers.{Cron, Manager, Supervisor}
import domain.automation.managers.hints.HintEffect
import domain.automation.subjects.{AgentRun, Approval}
import domain.automation.workflows.{ManagerKindDefinition, WorkflowDefinition}
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.principal.SystemRole
import domain.kernel.problem.{Outcome, Problem, Problems}
import domain.research.articles.{Article, ArticleService, CoverageService, Critique, Slug}
import domain.research.articles.review.{Ledger, LedgerService}
import domain.research.workflows.ReviewManagerPolicy.{Count, Marks}
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*

import java.util.concurrent.atomic.AtomicReference

final class ReviewManagerKind(
    articles: ArticleService,
    ledgers: LedgerService,
    coverage: CoverageService,
    goals: GoalService,
    approvals: ApprovalService,
    journal: StepJournal,
    compiled: CompileArticle.Codecs,
    states: ReviewManagerKind.States,
    options: RunOptions.Writer,
    standard: ReviewManagerPolicy.Settings
) extends ManagerKindDefinition:
  private val scanned = AtomicReference(Map.empty[(Manager.Id, ManagerKindDefinition.Item), Manager.Time])

  def kind: ManagerKindDefinition.Kind = ReviewManagerKind.kind
  def creator: Creator = ReviewManagerKind.creator(Creator.Workflow("review-manager"))
  def actsAs: SystemRole = SystemRole.ResearchKinds
  def items: Vector[ManagerKindDefinition.ItemKind] = Vector(
    ReviewManagerKind.itemKind(
      ReviewManagerPolicy.review,
      ReviewArticle.definition,
      ManagerKindDefinition.JobType(
        ManagerKindDefinition.JobType.Wire("review"),
        ManagerKindDefinition.JobType.Label("review an article"),
        ManagerKindDefinition.JobType.Priority(9),
        ManagerKindDefinition.JobType.Weight(3)
      ),
      Vector(
        Manager.Item.StateKey("history"),
        Manager.Item.StateKey("before"),
        Manager.Item.StateKey("reopened"),
        Manager.Item.StateKey("pairsBefore"),
        Manager.Item.StateKey("filterHits")
      )
    ),
    ReviewManagerKind.itemKind(
      ReviewManagerPolicy.inferFilter,
      InferFilter.definition,
      ManagerKindDefinition.JobType(
        ManagerKindDefinition.JobType.Wire("filter"),
        ManagerKindDefinition.JobType.Label("infer an article's filter"),
        ManagerKindDefinition.JobType.Priority(6),
        ManagerKindDefinition.JobType.Weight(1)
      ),
      Vector.empty
    ),
    ReviewManagerKind.itemKind(
      ReviewManagerPolicy.extend,
      CompileArticle.definition,
      ManagerKindDefinition.JobType(
        ManagerKindDefinition.JobType.Wire("extend"),
        ManagerKindDefinition.JobType.Label("extend an article"),
        ManagerKindDefinition.JobType.Priority(7),
        ManagerKindDefinition.JobType.Weight(1)
      ),
      Vector.empty
    )
  )
  def cron: Option[Cron.Text] = None
  def defaults: Manager.Config = Manager.Config.empty
    .modify(_.maxRuns)
    .setTo(Some(Manager.Config.Count.lift.carried(standard.maxRuns)))
    .modify(_.rounds)
    .setTo(Some(Manager.Config.Count.lift.carried(standard.rounds)))
    .modify(_.maxRunsPerArticle)
    .setTo(Some(Manager.Config.Count.lift.carried(standard.maxRunsPerArticle)))
    .modify(_.noProgressRuns)
    .setTo(Some(Manager.Config.Count.lift.carried(standard.noProgressRuns)))
    .modify(_.reopenLimit)
    .setTo(Some(Manager.Config.Count.lift.carried(standard.reopenLimit)))
    .modify(_.cooldownMinutes)
    .setTo(Some(Manager.Config.Minutes.lift.carried(standard.cooldownMinutes)))
    .modify(_.lowWater)
    .setTo(Some(Manager.Config.Count.lift.carried(standard.lowWater)))
    .modify(_.refillBatch)
    .setTo(Some(Manager.Config.Count.lift.carried(standard.refillBatch)))
    .modify(_.staleAfterDays)
    .setTo(Some(Manager.Config.Days.lift.carried(standard.staleAfterDays)))
    .modify(_.inferFilter)
    .setTo(Some(Manager.Config.Flag.lift.carried(standard.inferFilter)))
    .modify(_.extendMinNew)
    .setTo(Some(Manager.Config.Count.lift.carried(standard.extendMinNew)))
  def settingsKeys: Vector[ManagerKindDefinition.SettingKey] =
    val others = Set(
      ManagerKindDefinition.SettingKey("minSources"),
      ManagerKindDefinition.SettingKey("maxArticles"),
      ManagerKindDefinition.SettingKey("sweeps"),
      ManagerKindDefinition.SettingKey("autoIngest"),
      ManagerKindDefinition.SettingKey("autoIngestPerDay"),
      ManagerKindDefinition.SettingKey("autoApprove")
    )
    Manager.Config.known.filterNot(others.contains)

  def target(item: ManagerKindDefinition.Item, asked: Manager.Item.Target): Either[Problems, Manager.Item.Target] =
    existing(asked).flatMap {
      case Some(article) => Right(Manager.Item.Target.lift.carried(article.slug))
      case None          => Left(NonEmptyVector.one(ReviewManagerKind.Refused.NoArticle(asked)))
    }

  def expand(
      manager: Manager,
      item: ManagerKindDefinition.Item,
      asked: Vector[Manager.Item.Target],
      site: ManagerKindDefinition.Site
  ): Either[Problems, ManagerKindDefinition.Expansion] =
    Right(ManagerKindDefinition.Expansion(Vector.empty, Vector.empty))

  def added(manager: Manager, item: Manager.Item, site: ManagerKindDefinition.Site): Either[Problems, Unit] =
    val settings = ReviewManagerPolicy.effective(standard, manager.config)
    if item.kind != ReviewManagerPolicy.review || !ReviewManagerPolicy.Switch.on(settings.inferFilter) then Right(())
    else
      for
        article <- existing(item.target)
        known <- site.items(manager.id, Set.empty)
        _ <-
          if article.exists(_.filter.isEmpty) && !known
              .exists(found => found.kind == ReviewManagerPolicy.inferFilter && found.target == item.target)
          then
            site
              .add(
                Manager.Item.Added(
                  Manager.Item.Key(manager.id, ReviewManagerPolicy.inferFilter, item.target),
                  item.priority,
                  None,
                  Manager.Item.State.empty,
                  Manager.Item.Origin.Chain
                )
              )
              .map(_ => ())
          else Right(())
      yield ()

  def fire(manager: Manager, site: ManagerKindDefinition.Site): Either[Problems, Vector[Manager.Item.Added]] =
    selection(manager, site, ReviewManagerKind.Refill.Forced)

  def refill(manager: Manager, site: ManagerKindDefinition.Site): Either[Problems, Vector[Manager.Item.Added]] =
    selection(manager, site, ReviewManagerKind.Refill.BelowLowWater)

  def dispatch(
      manager: Manager,
      item: Manager.Item,
      site: ManagerKindDefinition.Site
  ): Either[Problems, ManagerKindDefinition.Dispatch] =
    val settings = ReviewManagerPolicy.effective(standard, manager.config)
    val budget = manager.config.budgetUsd.map(Manager.Config.Usd.budget)
    existing(item.target).flatMap {
      case None          => Right(ReviewManagerKind.gone)
      case Some(article) =>
        if item.kind == ReviewManagerPolicy.review then
          site.items(manager.id, ReviewManagerKind.open).flatMap { open =>
            if open.exists(found => found.kind == ReviewManagerPolicy.inferFilter && found.target == item.target) then
              Right(
                ManagerKindDefinition.Dispatch.Wait(ManagerKindDefinition.Note("its infer-filter item comes first"))
              )
            else
              for
                facts <- facts(article)
                marks <- states.marks(item.state)
              yield ManagerKindDefinition.Dispatch.Start(
                ReviewArticle.definition.id,
                states.written(
                  marks.modify(_.before).setTo(Some(facts.openMajors)).modify(_.pairsBefore).setTo(facts.openPairs),
                  item.state
                ),
                started(
                  manager,
                  ReviewArticle.definition,
                  RunOptions.none
                    .modify(_.fix)
                    .setTo(Some(RunOptions.Switch.On))
                    .modify(_.rounds)
                    .setTo(Some(RunOptions.Count.lift.carried(settings.rounds)))
                ),
                budget
              )
          }
        else if item.kind == ReviewManagerPolicy.inferFilter then
          Right(
            if article.filter.nonEmpty then
              ManagerKindDefinition.Dispatch.Settle(
                Manager.Item.Status.Done,
                Manager.Item.Outcome("the article records a filter already")
              )
            else
              ManagerKindDefinition.Dispatch.Start(
                InferFilter.definition.id,
                item.state,
                started(manager, InferFilter.definition, RunOptions.none),
                budget
              )
          )
        else
          Right(
            ManagerKindDefinition.Dispatch.Start(
              CompileArticle.definition.id,
              item.state,
              started(
                manager,
                CompileArticle.definition,
                RunOptions.none.modify(_.chainReview).setTo(Some(RunOptions.Switch.Off))
              ),
              budget
            )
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
    if item.kind == ReviewManagerPolicy.review then reviewed(manager, item, settled, site)
    else if item.kind == ReviewManagerPolicy.inferFilter then
      approvals.forRun(ReviewManagerKind.Runs.agentRun(settled.run)).map { found =>
        found.filter(_.proposed.kind == Approval.Kind("article-filter")).sortBy(_.id).lastOption match
          case None => ManagerKindDefinition.Verdict.Finished(Manager.Item.Outcome("no filter proposed"), item.state)
          case Some(record) =>
            record.state match
              case DecisionState.Open =>
                ManagerKindDefinition.Verdict.Wait(
                  record.id,
                  ManagerKindDefinition.Note("its filter waits for a decision")
                )
              case DecisionState.Approved =>
                ManagerKindDefinition.Verdict.Finished(Manager.Item.Outcome("filter recorded"), item.state)
              case DecisionState.Rejected | DecisionState.Failed =>
                ManagerKindDefinition.Verdict.Finished(Manager.Item.Outcome("filter not recorded"), item.state)
      }
    else
      extended(settled.run).map {
        case Some(written) if written.written == CompileArticle.Wrote.Written =>
          ManagerKindDefinition.Verdict.Finished(
            ReviewManagerPolicy.Said.outcome(s"extended (${written.why})"),
            item.state
          )
        case Some(written) =>
          ManagerKindDefinition.Verdict.Finished(
            ReviewManagerPolicy.Said.outcome(s"nothing appended: ${written.why}"),
            item.state
          )
        case None => ManagerKindDefinition.Verdict.Finished(Manager.Item.Outcome("nothing to extend"), item.state)
      }

  def afterDone(manager: Manager, item: Manager.Item, site: ManagerKindDefinition.Site): Either[Problems, Unit] =
    if item.kind != ReviewManagerPolicy.extend then Right(())
    else
      item.run.fold[Either[Problems, Unit]](Right(()))(run =>
        extended(run).flatMap {
          case Some(written) if written.written == CompileArticle.Wrote.Written =>
            site
              .add(
                Manager.Item.Added(
                  Manager.Item.Key(manager.id, ReviewManagerPolicy.review, item.target),
                  ReviewManagerKind.chained,
                  None,
                  Manager.Item.State.empty,
                  Manager.Item.Origin.Chain
                )
              )
              .map(_ => ())
          case Some(_) | None => Right(())
        }
      )

  def marks(item: Manager.Item): Vector[ManagerKindDefinition.Mark] =
    if item.kind != ReviewManagerPolicy.review then Vector.empty
    else
      states.marks(item.state).toOption.toVector.flatMap { marks =>
        Option
          .when(marks.history.nonEmpty)(
            ReviewManagerKind.mark(label = "runs", text = Count.said(Count.size(marks.history), "run"))
          )
          .toVector ++
          marks.history.lastOption
            .map(last => ReviewManagerKind.mark(label = "open MAJORs", text = Count.said(last.after, "open MAJOR"))) ++
          marks.before
            .map(before =>
              ReviewManagerKind.mark(label = "open MAJORs at start", text = Count.said(before, "open MAJOR"))
            ) ++
          marks.filterHits.map(hits => ReviewManagerKind.mark(label = "filter hits", text = Count.said(hits, "source")))
      }

  private def existing(target: Manager.Item.Target): Either[Problems, Option[Article]] =
    Slug.stated(Slug.Asked.lift.carried(target)) match
      case Left(_)     => Right(None)
      case Right(slug) =>
        articles.canonical(slug) match
          case Left(problems) if problems.toVector.forall(_.outcome == Outcome.NotFound) => Right(None)
          case Left(problems)                                                            => Left(problems)
          case Right(found)                                                              => articles.load(found)

  private def facts(article: Article): Either[Problems, ReviewManagerPolicy.Facts] =
    for
      ledger <- ledgers.ledger(article.slug)
      covered <- coverage.of(article)
    yield
      val majors = ledger.fold(Vector.empty[Ledger.Entry])(_.openMajors)
      ReviewManagerPolicy.Facts(
        openMajors = Count.size(majors),
        maxReopened = Count.most(majors.map(ReviewManagerKind.reopened)),
        escalated = Count.size(majors.filter(_.finding.escalated == Ledger.Escalated.Escalated)),
        churn =
          if majors.nonEmpty && majors.forall(entry => ReviewPanel.missingCritique(entry.finding)) then
            ReviewManagerPolicy.Churn.Churn
          else ReviewManagerPolicy.Churn.Progress,
        openPairs = covered.map(found => Count.size(found.critiques.filter(ReviewManagerKind.owed)))
      )

  private def reviewed(
      manager: Manager,
      item: Manager.Item,
      settled: ManagerKindDefinition.Settled,
      site: ManagerKindDefinition.Site
  ): Either[Problems, ManagerKindDefinition.Verdict] =
    val settings = ReviewManagerPolicy.effective(standard, manager.config)
    for
      article <- existing(item.target)
      marks <- states.marks(item.state)
      verdict <- article match
        case None =>
          Right(
            ManagerKindDefinition.Verdict.Stop(
              Manager.Item.Outcome("stopped: the article no longer exists"),
              None,
              item.state
            )
          )
        case Some(found) =>
          for
            known <- facts(found)
            hits <- coverage.of(found).map(_.map(covered => Count.lift.carried(covered.total)))
          yield ReviewManagerKind.verdict(
            ReviewManagerPolicy.evaluated(
              settings,
              found.slug,
              Count.lift.carried(item.attempts),
              marks,
              ReviewManagerKind.Runs.mark(settled.run),
              known
            ),
            states,
            item.state,
            hits,
            site.now
          )
    yield verdict

  private def extended(run: Id[RunJobs.Row]): Either[Problems, Option[CompileArticle.Written]] =
    journal
      .attempts(run)
      .map(attempts =>
        OutputComparison
          .Run(run, OutputComparison.Label("extend"), attempts)
          .output(CompileArticle.Step.write, compiled.written)
      )

  private def selection(
      manager: Manager,
      site: ManagerKindDefinition.Site,
      refill: ReviewManagerKind.Refill
  ): Either[Problems, Vector[Manager.Item.Added]] =
    val settings = ReviewManagerPolicy.effective(standard, manager.config)
    site.items(manager.id, Set.empty).flatMap { known =>
      val pending = Count.size(known.filter(_.status == Manager.Item.Status.Pending))
      val wanted = refill == ReviewManagerKind.Refill.Forced || Count.below(count = pending, limit = settings.lowWater)
      if !wanted || !Count.positive(settings.refillBatch) then Right(Vector.empty)
      else
        for
          scope <- scoped(manager)
          read <- ledgers.ledgers(scope.map(_.slug).toSet)
          stale <- staleOnes(manager, site, settings, known, scope)
          extensions <- extensions(manager, site, settings, known, scope)
          standing <- site.standing(manager.id)
          facets <-
            if standing.forall(_.effect.isEmpty) then Right(Map.empty[Manager.Item.Target, HintEffect.Facet])
            else ArticleFacets(articles, goals).of(scope.map(article => Manager.Item.Target.lift.carried(article.slug)))
        yield
          val itemed = known.filter(_.kind == ReviewManagerPolicy.review).map(_.target).toSet
          val free = scope.filterNot(article => itemed.contains(Manager.Item.Target.lift.carried(article.slug)))
          val majors = free
            .flatMap(article => read.get(article.slug).map(ledger => article.slug -> Count.size(ledger.openMajors)))
            .filter((_, count) => Count.positive(count))
            .sortBy((slug, count) => (-Count.number(count), slug))(using
              Ordering.Tuple2(using Ordering.Int, Ordering[Slug])
            )
          val unreviewed = free.filterNot(article => read.contains(article.slug)).map(_.slug)
          val filtered = scope.filter(_.filter.nonEmpty).map(_.slug).toSet
          val inferred = known
            .filter(_.kind == ReviewManagerPolicy.inferFilter)
            .flatMap(item => Slug.stated(Slug.Asked.lift.carried(item.target)).toOption)
            .toSet
          ReviewManagerPolicy
            .select(
              majors,
              unreviewed,
              stale,
              settings.refillBatch,
              settings.inferFilter,
              filtered = filtered,
              inferredBefore = inferred
            )
            .map(pick =>
              val target = Manager.Item.Target.lift.carried(pick.target)
              Manager.Item.Added(
                Manager.Item.Key(manager.id, pick.item, target),
                HintEffect.boosted(pick.priority, target, facets.get(target), standing),
                None,
                Manager.Item.State.empty,
                Manager.Item.Origin.Selection
              )
            ) ++ extensions
    }

  private def scoped(manager: Manager): Either[Problems, Vector[Article]] =
    val tags = manager.config.includeTags.getOrElse(Vector.empty).map(Article.Tag.lift.carried(_)).toSet
    for
      every <- articles.every
      linked <- manager.config.includeGoal.fold[Either[Problems, Option[Set[Slug]]]](Right(None))(goal =>
        goals.snapshot.map(state =>
          Some(
            ArticleObjectives
              .articles(state.goals)
              .getOrElse(goal, Vector.empty)
              .flatMap(subject => Slug.lift.parsed(subject).toOption)
              .toSet
          )
        )
      )
    yield every
      .filter(article => tags.isEmpty || article.tags.exists(tags.contains))
      .filter(article => linked.forall(_.contains(article.slug)))
      .sortBy(_.slug)

  private def due(manager: Manager, item: ManagerKindDefinition.Item, every: Count, now: Manager.Time): Boolean =
    val key = (manager.id, item)
    val last = scanned.get().get(key)
    val ready = last.forall(at => Ordering[Manager.Time].lteq(Manager.Time.after(at, Count.minutes(every)), now))
    if ready then
      val _ = scanned.updateAndGet(_.updated(key, now))
    ready

  private def staleOnes(
      manager: Manager,
      site: ManagerKindDefinition.Site,
      settings: ReviewManagerPolicy.Settings,
      known: Vector[Manager.Item],
      scope: Vector[Article]
  ): Either[Problems, Vector[(Slug, ReviewManagerPolicy.Staleness)]] =
    if !Count.positive(settings.staleAfterDays) || !due(
        manager,
        ReviewManagerPolicy.review,
        settings.staleScanMinutes,
        site.now
      )
    then Right(Vector.empty)
    else
      val inScope = scope.map(article => Manager.Item.Target.lift.carried(article.slug) -> article).toMap
      val converged = known
        .filter(item => item.kind == ReviewManagerPolicy.review && item.status == Manager.Item.Status.Done)
        .sorted(using Manager.Item.listed)
        .flatMap(item => inScope.get(item.target).map(item -> _))
      ReviewManagerKind
        .all(converged) { (item, article) =>
          states.marks(item.state).flatMap { marks =>
            val now = marks.filterHits match
              case None    => Right(None)
              case Some(_) => hitsOf(article)
            now.map(hits =>
              ReviewManagerPolicy
                .staleness(
                  converged = item.updated,
                  now = site.now,
                  days = settings.staleAfterDays,
                  hitsThen = marks.filterHits,
                  hitsNow = hits
                )
                .map(article.slug -> _)
            )
          }
        }
        .map(_.flatten)

  private def extensions(
      manager: Manager,
      site: ManagerKindDefinition.Site,
      settings: ReviewManagerPolicy.Settings,
      known: Vector[Manager.Item],
      scope: Vector[Article]
  ): Either[Problems, Vector[Manager.Item.Added]] =
    if !Count.positive(settings.extendMinNew) || !due(
        manager,
        ReviewManagerPolicy.extend,
        settings.staleScanMinutes,
        site.now
      )
    then Right(Vector.empty)
    else
      val busy = known.filter(item => ReviewManagerKind.open.contains(item.status)).map(_.target).toSet
      val recent = known
        .filter(item =>
          item.kind == ReviewManagerPolicy.extend && Ordering[Manager.Time]
            .gt(Manager.Time.after(item.updated, Count.days(settings.extendCooldownDays)), site.now)
        )
        .map(_.target)
        .toSet
      val candidates = scope
        .filter(_.filter.nonEmpty)
        .filterNot(article =>
          val target = Manager.Item.Target.lift.carried(article.slug)
          busy.contains(target) || recent.contains(target)
        )
        .take(Count.number(settings.refillBatch).max(1))
      ReviewManagerKind
        .all(candidates) { article =>
          coverage
            .of(article)
            .map(
              _.flatMap { covered =>
                val fresh = Count.size(covered.notUsed.filter(_.reason.isEmpty))
                Option.when(Count.reaches(count = fresh, limit = settings.extendMinNew))(
                  Manager.Item.Added(
                    Manager.Item
                      .Key(manager.id, ReviewManagerPolicy.extend, Manager.Item.Target.lift.carried(article.slug)),
                    Manager.Item.Priority.none,
                    None,
                    Manager.Item.State.empty,
                    Manager.Item.Origin.Selection
                  )
                )
              }
            )
        }
        .map(_.flatten)

  private def hitsOf(article: Article): Either[Problems, Option[Count]] =
    coverage.of(article).map(_.map(covered => Count.lift.carried(covered.total)))

object ReviewManagerKind:
  def kind: ManagerKindDefinition.Kind = ManagerKindDefinition.Kind("review")

  trait States:
    def marks(state: Manager.Item.State): Either[Problems, Marks]
    def written(marks: Marks, state: Manager.Item.State): Manager.Item.State

  enum Refill derives CanEqual:
    case Forced, BelowLowWater

  enum Refused extends Problem derives CanEqual:
    case NoArticle(target: Manager.Item.Target)
    def outcome: Outcome = Outcome.NotFound

  def open: Set[Manager.Item.Status] =
    Set(Manager.Item.Status.Pending, Manager.Item.Status.Held, Manager.Item.Status.Active)

  def chained: Manager.Item.Priority = Manager.Item.Priority(2)

  private[workflows] def creator(workflow: Creator.Workflow): Creator = Creator.Automated(
    Creator.Part.Unrecorded,
    Creator.Part.Known(workflow),
    Creator.Part.Known(Creator.Agent.Code),
    Creator.Part.Known(Creator.Surface.Internal)
  )

  private[workflows] def itemKind(
      name: ManagerKindDefinition.Item,
      workflow: WorkflowDefinition,
      job: ManagerKindDefinition.JobType,
      state: Vector[Manager.Item.StateKey]
  ): ManagerKindDefinition.ItemKind =
    ManagerKindDefinition.ItemKind(
      name,
      ManagerKindDefinition.Work.Pipeline(workflow.id),
      job,
      ManagerKindDefinition.ItemKind.Model.Uses,
      workflow.roles,
      state
    )

  private[workflows] def gone: ManagerKindDefinition.Dispatch =
    ManagerKindDefinition.Dispatch.Settle(
      Manager.Item.Status.Cancelled,
      Manager.Item.Outcome("the article no longer exists")
    )

  private def reopened(entry: Ledger.Entry): Count = Count.lift.carried(entry.reopened)

  private def owed(critique: Critique): Boolean =
    critique.state == Critique.State.Open &&
      (critique.src.citing == Critique.Citing.Cited || critique.dst.citing == Critique.Citing.Cited)

  private def mark(label: String, text: String): ManagerKindDefinition.Mark =
    ManagerKindDefinition.Mark(label = ReviewManagerPolicy.Said.note(label), text = ReviewManagerPolicy.Said.note(text))

  private def verdict(
      next: ReviewManagerPolicy.Next,
      states: States,
      state: Manager.Item.State,
      hits: Option[Count],
      now: Manager.Time
  ): ManagerKindDefinition.Verdict =
    next match
      case ReviewManagerPolicy.Next.Done(outcome, marks) =>
        ManagerKindDefinition.Verdict.Finished(
          Manager.Item.Outcome.lift.rewrapped(outcome),
          states.written(marks.modify(_.filterHits).setTo(hits), state)
        )
      case ReviewManagerPolicy.Next.Again(cooldown, marks, note) =>
        ManagerKindDefinition.Verdict.Again(
          cooldown.map(Manager.Time.after(now, _)),
          states.written(marks, state),
          note
        )
      case ReviewManagerPolicy.Next.Stop(outcome, task, marks) =>
        ManagerKindDefinition.Verdict.Stop(
          Manager.Item.Outcome.lift.rewrapped(outcome),
          Some(task),
          states.written(marks, state)
        )

  private[workflows] object Runs:
    def agentRun(run: Id[RunJobs.Row]): AgentRun.Id = ReviewManagerPolicy.Said.agentRun(run.toString)
    def mark(run: Id[RunJobs.Row]): ReviewManagerPolicy.RunMark.Run = ReviewManagerPolicy.Said.run(run.toString)

  private def all[A, B](values: Vector[A])(step: A => Either[Problems, B]): Either[Problems, Vector[B]] =
    values.foldLeft[Either[Problems, Vector[B]]](Right(Vector.empty))((done, value) =>
      for
        kept <- done
        next <- step(value)
      yield kept :+ next
    )
