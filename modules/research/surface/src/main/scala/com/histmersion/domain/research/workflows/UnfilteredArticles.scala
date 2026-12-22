package com.histmersion
package domain.research.workflows

import domain.automation.agents.{Checkpoint, RunService, RunSteps}
import domain.automation.approvals.{ApprovalService, DecisionPolicy, DecisionState}
import domain.automation.subjects.{AgentRun, Approval, Goal, OpenWork, Proposal, Subject}
import domain.automation.worklists.{QueueItem, QueueService}
import domain.kernel.creator.Creator
import domain.kernel.paging.Paging
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.library.search.{Facet, Filter, Search, SearchService}
import domain.library.sources.SourceService
import domain.research.articles.{Article, ArticleService, Coverage, CritiqueService, PutControllers, Slug}
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.text.Show.shown
import operations.grant.{Authorizer, Grant}
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector
import util.runtime.Live

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import java.time.Clock

final class UnfilteredArticles(
    settings: Live[InferFilter.Settings],
    articles: ArticleService,
    sources: SourceService,
    search: SearchService,
    approvals: ApprovalService,
    proposals: ApprovalService.Proposals,
    settlement: ApprovalService.Effects,
    policy: Live[DecisionPolicy],
    queues: QueueService,
    authorizer: Authorizer,
    clock: Clock
) extends InferFilter.Owner,
      InferFilter.Reach:
  import UnfilteredArticles.*

  def load(record: RunService.Record): Either[Problems, InferFilter.Loaded] = authorizer
    .lend(Grant.ResearchRead, principal(record)) {
      val config = settings.current
      for
        asked <- Slug.parsed(Slug.Asked.lift.carried(record.row.target)).left.map(PutControllers.refused)
        slug <- articles.canonical(asked)
        article <- articles.load(slug).flatMap(_.toRight(NonEmptyVector.one(Article.Problem.Missing(asked))))
        cited <- CritiqueService.cited(sources, article)
        shown = FilterInference.Count.first(config.shown, cited)
        known <- if shown.isEmpty then Right(Vector.empty) else sources.known(shown.toSet, Set.empty).map(_.sources)
        topics <- vocabulary(record, Facet.Field.Topics)
        tags <- vocabulary(record, Facet.Field.Tags)
      yield InferFilter.Loaded(
        slug = article.slug,
        title = article.title,
        kind = Article.Kind.word(article.kind),
        summary = article.summary,
        tags = article.tags,
        recorded = if article.filter.isDefined then InferFilter.Recorded.Already else InferFilter.Recorded.Missing,
        cited = cited,
        citedLines = shown.flatMap(citekey =>
          known
            .find(_.citekey == citekey)
            .map(source =>
              Text.line(
                s"[[${citekey.shown}]] — ${source.title.shown}${source.year.fold("")(year => s" (${year.shown})")}"
              )
            )
        ),
        excerpt = InferFilter.Text.excerpt(article.body, config.excerpt),
        topics = topics,
        vocabulary = tags
      )
    }
    .flatten

  def reach(
      record: RunService.Record,
      slug: Slug,
      filter: Article.Filter,
      cited: Vector[Citekey],
      sample: FilterInference.Count
  ): Either[Problems, FilterInference.Reach] = authorizer
    .lend(Grant.LibraryRead, principal(record)) {
      for
        asked <- Coverage.selecting(slug, filter)
        most <- Search.Selection.Most.lift
          .parsed(FilterInference.Count.plus(one = sample, other = FilterInference.Count.of(cited)))
          .left
          .map(PutControllers.refused)
        selected <- search.selection(asked, most)
        members <- search.membership(asked, cited.toSet)
      yield FilterInference.Reach(
        total = FilterInference.Count.lift.carried(selected.total),
        citedIn = members.members,
        sample = FilterInference.Count.first(sample, selected.sources.map(_.citekey).filterNot(cited.contains))
      )
    }
    .flatten

  private def vocabulary(record: RunService.Record, field: Facet.Field): Either[Problems, Vector[InferFilter.Text]] =
    authorizer
      .lend(Grant.LibraryRead, principal(record)) {
        search
          .facets(Facet.Asked(field, None, Filter.everything, Paging.Size(40)))
          .map(_.map(row => InferFilter.Text.lift.carried(row.value)))
      }
      .flatten

  def record(
      record: RunService.Record,
      loaded: InferFilter.Loaded,
      inferred: FilterInference.Inferred,
      writes: RunSteps.Writes,
      observations: RunSteps.Observations
  )(using Creator): Either[Problems, InferFilter.Proposed] =
    inferred.proposal match
      case None =>
        Right(
          InferFilter.Proposed(
            None,
            InferFilter.Applied.Nothing,
            Text.outcome(s"no filter passed the checks: ${inferred.reasons.map(_.shown).mkString("; ").take(600)}")
          )
        )
      case Some(proposal) =>
        val subject = Proposal.Filter(Text.filtered(proposal))
        val payload = proposals.subject(subject)
        val what = Text.what(proposal)
        writes.write(Checkpoint.Output.lift.carried(payload))(
          authorizer
            .lend(Grant.ResearchWrite, principal(record)) {
              approvals
                .propose(
                  ApprovalService.Proposed(
                    kind = Kind,
                    subject = Subject.lift.carried(proposal.slug),
                    run = Some(Text.run(record)),
                    seq = None,
                    payload = payload
                  ),
                  if RunJobs.Origin.mode(record.row.specification.origin) == RunJobs.Origin.Mode.Manual then
                    policy.current.modify(_.authority).setTo(Set(Kind))
                  else policy.current.modify(_.authority).setTo(Set.empty)
                )(settlement)
                .flatMap { opened =>
                  opened.state match
                    case DecisionState.Approved =>
                      Right(
                        InferFilter.Proposed(
                          Some(opened.id),
                          InferFilter.Applied.Recorded,
                          Text.outcome(s"filter recorded: $what")
                        )
                      )
                    case DecisionState.Open =>
                      Right(
                        InferFilter.Proposed(
                          Some(opened.id),
                          InferFilter.Applied.Waiting,
                          Text.outcome(s"approval ${opened.id.shown} waits for a person: $what")
                        )
                      )
                    case DecisionState.Failed | DecisionState.Rejected =>
                      val failed =
                        Text.outcome(s"approval ${opened.id.shown} was not applied: ${opened.result.fold("")(_.shown)}")
                      observations
                        .warning(RunJobs.Warning.lift.carried(failed))
                        .map(_ => InferFilter.Proposed(Some(opened.id), InferFilter.Applied.Nothing, failed))
                }
            }
            .flatten
        )(
          InferFilter.Proposed(
            None,
            InferFilter.Applied.Nothing,
            Text.outcome(s"no approval opened (dry run: not written): $what")
          )
        )

  def close(
      record: RunService.Record,
      loaded: InferFilter.Loaded,
      outcome: InferFilter.Outcome,
      writes: RunSteps.Writes,
      observations: RunSteps.Observations
  )(using Creator): Either[Problems, RunJobs.Progress] =
    val line = Text.progress(
      s"infer-filter [[${loaded.slug.shown}]]: ${outcome.shown} (agent run ${record.row.id.shown.take(8)})"
    )
    for
      _ <- writes.write(Text.document(line))(
        queues
          .addition(
            QueueItem.Addition(
              list = QueueItem.List.Log,
              text = QueueItem.Text.lift.carried(line),
              topic = Some(QueueItem.Topic.day(clock)),
              status = QueueItem.Status.Open,
              reason = None,
              createdAt = None,
              goal = record.row.specification.goal.map(Goal.Slug.lift.carried(_)),
              job = Some(QueueItem.Job.lift.carried(Text.run(record)))
            )
          )
          .map(_ => ())
      )(())
      _ <- observations.finished(line, None)
    yield line

  private def principal(record: RunService.Record): Principal = record.row.starter.getOrElse(Principal.Anonymous)

object UnfilteredArticles:
  private def Kind: Approval.Kind = Approval.Kind("article-filter")

  private object Text extends Newtype[String, Pure]:
    private[UnfilteredArticles] def line(value: String): InferFilter.Text = InferFilter.Text.lift.carried(carry(value))
    private[UnfilteredArticles] def outcome(value: String): InferFilter.Outcome =
      InferFilter.Outcome.lift.carried(carry(value))
    private[UnfilteredArticles] def progress(value: String): RunJobs.Progress =
      RunJobs.Progress.lift.carried(carry(value))
    private[UnfilteredArticles] def run(record: RunService.Record): AgentRun.Id =
      AgentRun.Id.lift.carried(carry(record.row.id.shown))
    private[UnfilteredArticles] def document(line: RunJobs.Progress): Checkpoint.Output =
      Checkpoint.Output.lift.carried(carry(writeToString(unwrap(lift.carried(line)))))
    private[UnfilteredArticles] def what(proposal: FilterInference.Proposal): String =
      val total = proposal.total.shown
      s"${line(proposal.filter)} → $total source${if total == "1" then "" else "s"}, " +
        s"${proposal.citedIn.shown} of ${proposal.cited.shown} cited"

    private def line(filter: Article.Filter): String =
      Vector(
        filter.query.map(query => s"\"${query.shown}\""),
        Option.when(filter.topics.nonEmpty)(s"topics ${filter.topics.map(_.shown).mkString(", ")}"),
        Option.when(filter.tags.nonEmpty)(s"tags ${filter.tags.map(_.shown).mkString(", ")}")
      ).flatten.mkString(" · ")

    private[UnfilteredArticles] def filtered(proposal: FilterInference.Proposal): Proposal.Filtered =
      Proposal.Filtered(
        slug = Subject.lift.carried(proposal.slug),
        filter = Proposal.Selection(
          query = proposal.filter.query.map(OpenWork.Text.lift.carried(_)),
          topics = proposal.filter.topics.map(OpenWork.Text.lift.carried(_)),
          tags = proposal.filter.tags.map(OpenWork.Text.lift.carried(_)),
          status = proposal.filter.status.map(OpenWork.Text.lift.carried(_)),
          places = proposal.filter.places.map(OpenWork.Text.lift.carried(_)),
          authors = proposal.filter.authors.map(OpenWork.Text.lift.carried(_)),
          from = None,
          to = None,
          extraQueries = proposal.filter.extraQueries.map(OpenWork.Text.lift.carried(_))
        ),
        rationale = OpenWork.Text.lift.carried(proposal.rationale),
        total = OpenWork.Number.lift.carried(proposal.total),
        cited = OpenWork.Number.lift.carried(proposal.cited),
        citedIn = OpenWork.Number.lift.carried(proposal.citedIn),
        missed = proposal.missed.map(Subject.lift.carried(_)),
        sample = proposal.sample.map(Subject.lift.carried(_))
      )
