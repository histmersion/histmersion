package com.histmersion
package domain.research.workflows

import domain.automation.agents.{Checkpoint, RunOptions, RunService, RunSteps}
import domain.automation.subjects.{AgentRun, Goal}
import domain.automation.worklists.{QueueItem, QueueService}
import domain.kernel.creator.Creator
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.library.formatting.Format
import domain.library.sources.{Source, SourceService}
import domain.research.articles.{
  Article,
  ArticleService,
  Coverage,
  CoverageService,
  CritiqueService,
  Draft,
  DraftService,
  FormattingService,
  PutControllers,
  Slug
}
import domain.research.articles.review.{Ledger, LedgerService}
import kernel.Newtype
import kernel.boundary.text.Show.shown
import operations.grant.{Authorizer, Grant}
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector
import util.runtime.Live

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import java.time.Clock

final class ReviewedArticles(
    live: Live[ReviewArticle.Settings],
    reader: RunOptions.Reader,
    site: ReviewedArticles.Site,
    writes: ReviewWrites,
    clock: Clock
) extends ReviewArticle.Owner:
  import ReviewedArticles.*

  def settings: ReviewArticle.Settings = live.current

  def run(record: RunService.Record): AgentRun.Id = Text.run(record)

  def options(record: RunService.Record): Either[Problems, ReviewArticle.Options] =
    reader
      .read(record.row.params)
      .map(read =>
        ReviewArticle.Options(
          fixing = read.fix match
            case Some(RunOptions.Switch.On)         => ReviewArticle.Fixing.Fixes
            case Some(RunOptions.Switch.Off) | None => ReviewArticle.Fixing.Reviews,
          rounds = read.rounds.map(ReviewPanel.Count.lift.carried(_))
        )
      )

  def ledger(record: RunService.Record): Either[Problems, Ledger] =
    reading(record) {
      for
        slug <- slugOf(record)
        found <- site.ledgers.ledger(slug)
      yield found.getOrElse(Ledger(slug, Vector.empty, Vector.empty, None))
    }

  def snapshot(
      record: RunService.Record,
      unwritten: Option[Article.Body],
      reasons: Vector[ReviewArticle.Aside]
  ): Either[Problems, ReviewArticle.Snapshot] =
    reading(record) {
      val config = live.current
      for
        slug <- slugOf(record)
        article <- site.articles.load(slug).flatMap(_.toRight(NonEmptyVector.one(Article.Problem.Missing(slug))))
        text = Text.cut(unwritten.getOrElse(article.body), config.articleChars)
        shown = article.modify(_.body).setTo(text.body)
        coverage <- site.coverage.of(shown)
        cited <- CritiqueService.cited(site.sources, shown)
        known <-
          if cited.isEmpty then Right(Vector.empty) else site.sources.known(cited.toSet, Set.empty).map(_.sources)
        critiques <- site.critiques.checklist(shown)
      yield ReviewArticle.Snapshot(
        slug = article.slug,
        title = article.title,
        kind = Article.Kind.word(article.kind),
        body = text.body,
        updatedAt = Some(article.updated),
        truncated = text.truncated,
        coverage = coverage.map(Text.filtered),
        cited = cited.map(citekey => Text.reference(citekey, known.find(_.citekey == citekey))),
        critiques = critiques
      )
    }

  def mechanical(
      record: RunService.Record,
      snapshot: ReviewArticle.Snapshot,
      before: Option[Article.Body],
      observations: RunSteps.Observations
  ): Either[Problems, Vector[Ledger.Finding]] =
    reading(record) {
      for
        checked <- site.drafts.checked(snapshot.slug, Draft.Whole(snapshot.body), Some(snapshot.kind))
        introduced <- before.fold[Either[Problems, Vector[Format.Issue]]](Right(Vector.empty)) { previous =>
          for
            old <- site.formatting.issues(previous, None)
            now <- site.formatting.issues(snapshot.body, None)
          yield now
            .filter(_.severity == Format.Severity.Error)
            .filterNot(issue => old.exists(held => held.rule == issue.rule && held.excerpt == issue.excerpt))
        }
      yield ReviewPanel.mechanical(
        snapshot.kind,
        snapshot.body,
        if snapshot.coverage.isDefined then ReviewPanel.Sections.Generated else ReviewPanel.Sections.Given,
        checked.issues,
        introduced,
        snapshot.coverage.toVector
      )
    }

  def persist(record: RunService.Record, ledger: Ledger, changes: RunSteps.Writes)(using
      Creator
  ): Either[Problems, Ledger] = writes.ledger(record, ledger, changes)

  def reasons(
      record: RunService.Record,
      slug: Slug,
      asides: Vector[ReviewArticle.Aside],
      changes: RunSteps.Writes,
      observations: RunSteps.Observations
  )(using Creator): Either[Problems, Unit] = writes.reasons(record, slug, asides, changes, observations)

  def propose(
      record: RunService.Record,
      merged: ReviewArticle.Merged,
      changes: RunSteps.Writes,
      observations: RunSteps.Observations
  )(using Creator): Either[Problems, Vector[ReviewArticle.Line]] =
    if record.row.dry == RunJobs.Dry.Yes then Right(merged.proposals.map(_ => Text.dryProposal))
    else writes.propose(record, merged, observations)

  def patch(
      record: RunService.Record,
      snapshot: ReviewArticle.Snapshot,
      fix: ReviewArticle.Fix,
      changes: RunSteps.Writes,
      observations: RunSteps.Observations
  )(using Creator): Either[Problems, ReviewArticle.Patched] =
    writes.patch(record, snapshot, fix, changes, observations)

  def warn(observations: RunSteps.Observations, line: ReviewArticle.Line): Either[Problems, Unit] =
    observations.warning(RunJobs.Warning.lift.carried(line))

  def record(
      record: RunService.Record,
      end: ReviewArticle.End,
      changes: RunSteps.Writes,
      observations: RunSteps.Observations
  )(using creator: Creator): Either[Problems, ReviewArticle.Line] =
    val config = live.current
    val line = ReviewArticle.line(end, run(record))
    val progress = RunJobs.Progress.lift.carried(line)
    for
      _ <- changes.write(Text.document(line))(
        site.queues
          .addition(
            QueueItem.Addition(
              list = QueueItem.List.Log,
              text = QueueItem.Text.lift.carried(line),
              topic = Some(QueueItem.Topic.day(clock)),
              status = QueueItem.Status.Open,
              reason = None,
              createdAt = None,
              goal = record.row.specification.goal.map(Goal.Slug.lift.carried(_)),
              job = Some(QueueItem.Job.lift.carried(run(record)))
            )
          )
          .map(_ => ())
      )(())
      task <- backlog(record, end.ledger, config, changes)
      _ <- writes.ledger(record, end.ledger.modify(_.task).setTo(task), changes)
      _ <- observations.finished(progress, None)
    yield line

  private def backlog(
      record: RunService.Record,
      ledger: Ledger,
      config: ReviewArticle.Settings,
      changes: RunSteps.Writes
  )(using Creator): Either[Problems, Option[Ledger.Task]] =
    val id = run(record)
    for
      open <- site.queues.scoped(QueueItem.List.Tasks, QueueItem.Scope.Listed(QueueItem.Breadth.Open))
      current = ledger.task
        .flatMap(task => open.find(item => Text.same(item.id, task)))
        .orElse(
          open.filter(item => Ledger.Backlog.collapsed(ledger.slug, Text.backlog(item.text))).sortBy(_.id).headOption
        )
      kept <- ledger.backlog(id, config.backlogChars) match
        case Some(text) =>
          current match
            case Some(item) =>
              changes
                .write(Text.document(text))(
                  site.queues.patched(item.id, Text.rewrite(text)).map(found => Option(found.id))
                )(Some(item.id))
            case None =>
              changes.write(Text.document(text))(
                site.queues
                  .addition(
                    QueueItem.Addition(
                      list = QueueItem.List.Tasks,
                      text = QueueItem.Text.lift.carried(text),
                      topic = Some(Text.topic),
                      status = QueueItem.Status.Open,
                      reason = None,
                      createdAt = None,
                      goal = record.row.specification.goal.map(Goal.Slug.lift.carried(_)),
                      job = Some(QueueItem.Job.lift.carried(id))
                    )
                  )
                  .map(found => Option(found.id))
              )(None)
        case None =>
          current
            .fold[Either[Problems, Unit]](Right(()))(item =>
              changes.write(Text.closing(item.id))(site.queues.patched(item.id, Text.done(id)).map(_ => ()))(())
            )
            .map(_ => None)
      superseded = open.filter(item =>
        !current.exists(_.id == item.id) && !kept.contains(item.id) &&
          (Ledger.Backlog.legacy(ledger.slug, Text.backlog(item.text)) ||
            Ledger.Backlog.collapsed(ledger.slug, Text.backlog(item.text)))
      )
      _ <- superseded.foldLeft[Either[Problems, Unit]](Right(())) { (done, item) =>
        done.flatMap(_ =>
          changes.write(Text.closing(item.id))(site.queues.patched(item.id, Text.done(id)).map(_ => ()))(())
        )
      }
    yield kept.map(Text.task)

  private def slugOf(record: RunService.Record): Either[Problems, Slug] =
    Slug
      .parsed(Slug.Asked.lift.carried(record.row.target))
      .left
      .map(PutControllers.refused)
      .flatMap(site.articles.canonical)

  private def reading[A](record: RunService.Record)(work: => Either[Problems, A]): Either[Problems, A] =
    site.authorizer.lend(Grant.ResearchRead, record.row.starter.getOrElse(Principal.Anonymous))(work).flatten

object ReviewedArticles:
  final case class Site(
      articles: ArticleService,
      sources: SourceService,
      ledgers: LedgerService,
      coverage: CoverageService,
      critiques: CritiqueService,
      drafts: DraftService,
      formatting: FormattingService,
      queues: QueueService,
      authorizer: Authorizer
  )

  final private case class Cut(body: Article.Body, truncated: ReviewArticle.Snapshot.Truncated)

  private object Text extends Newtype[String, Pure]:
    private[ReviewedArticles] def cut(body: Article.Body, chars: ReviewPanel.Count): Cut =
      val text = body.shown
      val most = ReviewPanel.Count.number(chars)
      if most > 0 && text.length > most then
        Cut(Article.Body.lift.carried(carry(text.take(most))), ReviewArticle.Snapshot.Truncated.Truncated)
      else Cut(body, ReviewArticle.Snapshot.Truncated.Whole)

    private[ReviewedArticles] def reference(
        citekey: Citekey,
        source: Option[Source]
    ): ReviewArticle.Snapshot.Reference =
      ReviewArticle.Snapshot.Reference(
        citekey = citekey,
        title = source.map(_.title),
        year = source.flatMap(_.year),
        status = source.map(_.status),
        authors = source.toVector.flatMap(_.authors),
        doi = source.flatMap(_.doi)
      )

    private[ReviewedArticles] def filtered(coverage: Coverage): ReviewArticle.Snapshot.Filtered =
      ReviewArticle.Snapshot.Filtered(
        filter = coverage.filter,
        line = ReviewArticle.Snapshot.Line.lift.carried(carry(line(coverage.filter))),
        total = coverage.total,
        checked = coverage.checked,
        cited = coverage.cited.map(source => reference(source.citekey, Some(source))),
        notUsed = coverage.notUsed.map(entry =>
          ReviewArticle.Snapshot.Unused(reference(entry.source.citekey, Some(entry.source)), entry.reason)
        ),
        citedOutside = coverage.citedOutside,
        statuses = coverage.statuses,
        edges = coverage.edges,
        searches = coverage.searches,
        reasons = coverage.reasons,
        drift = coverage.drift,
        leads = Vector.empty,
        critiques = coverage.critiques
      )

    private def line(filter: Article.Filter): String =
      Vector(
        filter.query.map(query => s"\"${query.shown}\""),
        Option.when(filter.topics.nonEmpty)(s"topics ${filter.topics.map(_.shown).mkString(", ")}"),
        Option.when(filter.tags.nonEmpty)(s"tags ${filter.tags.map(_.shown).mkString(", ")}")
      ).flatten.mkString(" · ")

    private[ReviewedArticles] def run(record: RunService.Record): AgentRun.Id =
      AgentRun.Id.lift.carried(carry(record.row.id.shown))

    private[ReviewedArticles] def dryProposal: ReviewArticle.Line =
      ReviewArticle.Line.lift.carried(carry("dry run: the proposal was not opened"))

    private[ReviewedArticles] def document[A, C](line: A)(using
        Newtype.Lift[A, String, C]
    ): Checkpoint.Output =
      val text = unwrap(lift.carried(line))
      Checkpoint.Output.lift.carried(
        carry("\"" + text.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\"")
      )

    private[ReviewedArticles] def closing(id: QueueItem.Id): Checkpoint.Output =
      Checkpoint.Output.lift.carried(carry(s"{\"done\":${id.shown}}"))

    private[ReviewedArticles] def backlog(text: QueueItem.Text): Ledger.Backlog = Ledger.Backlog.lift.carried(text)

    private[ReviewedArticles] def same(id: QueueItem.Id, task: Ledger.Task): Boolean = id.shown == task.shown

    private[ReviewedArticles] def task(id: QueueItem.Id): Ledger.Task = Ledger.Task.lift.carried(id)

    private[ReviewedArticles] def topic: QueueItem.Topic = QueueItem.Topic.lift.carried(carry("agent review"))

    private[ReviewedArticles] def rewrite(text: Ledger.Backlog): QueueItem.Patch =
      QueueItem.Patch(
        status = None,
        text = Some(QueueItem.Text.lift.carried(text)),
        topic = None,
        reason = None,
        goal = None,
        closedJob = None,
        actor = None
      )

    private[ReviewedArticles] def done(run: AgentRun.Id): QueueItem.Patch =
      QueueItem.Patch(
        status = Some(QueueItem.Status.Done),
        text = None,
        topic = None,
        reason =
          Some(Some(QueueItem.Reason.lift.carried(carry(s"no MAJOR open after agent run ${run.shown.take(8)}")))),
        goal = None,
        closedJob = Some(Some(QueueItem.Job.lift.carried(run))),
        actor = None
      )
