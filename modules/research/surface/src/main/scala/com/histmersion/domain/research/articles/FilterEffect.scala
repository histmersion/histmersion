package com.histmersion
package domain.research.articles

import domain.automation.approvals.ApprovalService
import domain.automation.subjects.{Approval, OpenWork, Proposal}
import domain.automation.workflows.ApprovalEffect
import domain.kernel.creator.Creator
import domain.kernel.grant.{Granted, Permission}
import domain.kernel.problem.{Outcome, Problem, Problems}
import domain.kernel.time.Year
import kernel.Newtype
import operations.grant.{Authorizer, Grant}
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure

final class FilterEffect(
    proposals: ApprovalService.Proposals,
    articles: ArticleService,
    writing: WritingService,
    authorizer: Authorizer
) extends ApprovalEffect.Transactional:
  def subject: ApprovalEffect.Subject = ApprovalEffect.Subject("article-filter")

  def apply(
      record: ApprovalService.Record
  )(using granted: Granted[Permission.ResearchWrite], creator: Creator): Either[Problems, ApprovalService.Result] =
    authorizer
      .lend(Grant.ResearchWrite, granted.principal) {
        for
          content <- proposals.read(record)
          proposed <- content match
            case ApprovalService.Content.Subject(Proposal.Filter(value)) => Right(value)
            case ApprovalService.Content.Source(_) | ApprovalService.Content.Plan(_) |
                ApprovalService.Content.Subject(Proposal.Articles(_) | Proposal.Published(_) | Proposal.Hint(_)) =>
              Left(NonEmptyVector.one(ApprovalService.Refused.Unreadable(record.id)))
          _ <-
            if proposed.slug == record.proposed.subject then Right(())
            else Left(NonEmptyVector.one(ApprovalService.Refused.Unreadable(record.id)))
          slug <- Slug
            .parsed(Slug.Asked.lift.carried(proposed.slug))
            .left
            .map(_ => NonEmptyVector.one(ApprovalService.Refused.Unreadable(record.id)))
          filter <- FilterEffect.filter(proposed.filter, record.id)
          canonical <- articles.canonical(slug)
          current <- articles.load(canonical).flatMap(_.toRight(NonEmptyVector.one(Article.Problem.Missing(slug))))
          _ <- current.filter.fold[Either[Problems, Unit]](Right(()))(_ =>
            Left(NonEmptyVector.one(FilterEffect.Refused.Recorded(canonical)))
          )
          _ <- writing.patch(
            canonical,
            Article.Patch.Asked(
              title = None,
              summary = None,
              body = None,
              append = None,
              section = None,
              tags = None,
              regions = None,
              period = None,
              kind = None,
              expected = None,
              filter = Some(filter),
              reasons = Vector.empty,
              critiques = Vector.empty
            ),
            WritingService.Gate.Lenient,
            creator
          )
        yield ApprovalService.Result("applied: article coverage filter")
      }
      .flatten

object FilterEffect:
  enum Refused extends Problem derives CanEqual:
    case Recorded(slug: Slug)

    def outcome: Outcome = Outcome.Conflict

  private object Number extends Newtype[Int, Pure]:
    def year(value: OpenWork.Number, id: Approval.Id): Either[Problems, Year] =
      Year
        .fromLong(unwrap(lift.carried(value)).toLong)
        .left
        .map(_ => NonEmptyVector.one(ApprovalService.Refused.Unreadable(id)))

  private def filter(
      value: Proposal.Selection,
      id: Approval.Id
  ): Either[Problems, Article.Filter] =
    for
      from <- value.from.fold[Either[Problems, Option[Year]]](Right(None))(Number.year(_, id).map(Some(_)))
      to <- value.to.fold[Either[Problems, Option[Year]]](Right(None))(Number.year(_, id).map(Some(_)))
    yield Article.Filter(
      query = value.query.map(Article.Filter.Query.lift.carried(_)),
      topics = value.topics.map(Article.Filter.Topic.lift.carried(_)),
      tags = value.tags.map(Article.Tag.lift.carried(_)),
      status = value.status.map(Article.Filter.Status.lift.carried(_)),
      places = value.places.map(Article.Filter.Place.lift.carried(_)),
      authors = value.authors.map(Article.Filter.Author.lift.carried(_)),
      from = from,
      to = to,
      extraQueries = value.extraQueries.map(Article.Filter.Query.lift.carried(_))
    )
