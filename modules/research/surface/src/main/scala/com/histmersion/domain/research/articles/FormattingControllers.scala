package com.histmersion
package domain.research.articles

import api.library.formatting.{FormatIssue, FormatReport}
import api.research.articles.{Draft, Slug as WireSlug}
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.library.formatting.Format
import operations.registry.{Caller, RequestedCreator}
import util.nonempty.NonEmptyVector

final class FormattingControllers(
    articles: ArticleService,
    formatting: FormattingService,
    wording: FormattingControllers.Wording
):
  def shown(article: Article): Either[Problems, Vector[FormatIssue]] =
    formatting.issues(article.body, article.summary).map(_.map(wording.issue))

  def lint(asked: WireSlug): Either[Problems, FormatReport] =
    for
      found <- stored(asked)
      issues <- shown(found)
    yield report(found, issues, Vector.empty)

  def fix(asked: WireSlug, caller: Caller)(using Granted.ResearchWrite): Either[Problems, FormatReport] =
    for
      creator <- RequestedCreator.of(caller)
      found <- stored(asked)
      repaired <- formatting.repaired(found, creator)
    yield report(
      repaired.article,
      repaired.issues.map(wording.issue),
      repaired.done.map(done => wording.fixed(done.field, done.applied))
    )

  def text(asked: Draft.Asked.Text): Either[Problems, FormatReport] =
    val field = asked.field match
      case None | Some(Draft.Asked.Text.Field.Body) => Format.Field.Body
      case Some(Draft.Asked.Text.Field.Summary)     => Format.Field.Summary
      case Some(Draft.Asked.Text.Field.Notes)       => Format.Field.Notes
    val repair =
      if asked.fix.contains(Draft.Asked.Text.Fix(literal = true)) then FormattingService.Repair.Fix
      else FormattingService.Repair.Report
    formatting
      .unsaved(Format.Text.lift.carried(asked.text), field, repair)
      .map(unsaved =>
        FormatReport(
          subject = FormatReport.Subject("text"),
          issues = unsaved.issues.map(wording.issue),
          fixed = unsaved.done.map(done => wording.fixed(done.field, done.applied)),
          text = Option.when(repair == FormattingService.Repair.Fix)(FormatReport.Text.lift.carried(unsaved.text))
        )
      )

  private def stored(asked: WireSlug): Either[Problems, Article] =
    for
      slug <- Slug
        .parsed(Slug.Asked.lift.carried(asked))
        .left
        .map(refusal => NonEmptyVector.one(ArticlesControllers.Problem.Malformed(refusal.newtype)))
      current <- articles.canonical(slug)
      stored <- articles.load(current)
      found <- stored.toRight[Problems](NonEmptyVector.one(Article.Problem.Missing(slug)))
    yield found

  private def report(article: Article, issues: Vector[FormatIssue], fixed: Vector[FormatReport.Fixed]): FormatReport =
    FormatReport(
      subject = FormatReport.Subject.lift.carried(article.slug),
      issues = issues,
      fixed = fixed,
      text = None
    )

object FormattingControllers:
  trait Wording:
    def issue(issue: Format.Issue): FormatIssue
    def fixed(field: Format.Field, applied: Format.Applied): FormatReport.Fixed
