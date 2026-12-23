package com.histmersion
package domain.research.articles

import api.research.articles.{Audit as Wire, Slug as WireSlug}
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.library.formatting.Format
import kernel.Newtype
import kernel.boundary.text.Show.shown

import io.github.iltotore.iron.constraint.any.Pure

final class AuditControllers(audits: AuditService, wording: AuditControllers.Wording):
  import AuditControllers.*

  def reports(rules: Vector[Wire.Rule], limit: Wire.Limit): Either[Problems, Vector[Wire]] =
    audits.report(rules.map(domain)).map(_.map(audit => reported(audit, limit)))

  def fix(rules: Vector[Wire.Rule])(using Granted.ResearchRepair): Either[Problems, Wire.Fixed] =
    audits.fix(rules.map(domain)).map(done => Wire.Fixed(done.map(fixed => Wire.Applied.lift.carried(applied(fixed)))))

  private def reported(audit: Audit, limit: Wire.Limit): Wire =
    val rule = wire(audit.rule)
    Wire(
      rule = rule,
      description = rule.description,
      count = Wire.Count.lift.carried(Audit.Count.of(audit.items.size)),
      items = audit.items
        .take(Audit.Count.lift.carried(limit).size.max(0))
        .map(item =>
          Wire.Item(
            citekey = WireSlug.lift.carried(item.slug),
            detail = Wire.Detail.lift.carried(Line.of(text(item.detail)))
          )
        )
    )

  private def text(detail: Audit.Detail): String = detail match
    case Audit.Detail.Dangling(target) => s"[[${target.shown}]] resolves to nothing"
    case Audit.Detail.Filler(matches)  =>
      val more = if matches.sizeIs > 3 then s" (+${(matches.size - 3).toString} more)" else ""
      s"filler: ${matches.take(3).map(_.shown).mkString(", ")}$more"
    case Audit.Detail.Uncited(paragraphs, first) =>
      s"${paragraphs.shown} paragraph(s) with no [[citekey]]: \"${first.shown.take(60)}…\""
    case Audit.Detail.Summarised(lack) =>
      lack match
        case Article.Summary.Lack.Missing               => "no summary"
        case Article.Summary.Lack.StandIn(summary)      => s"stand-in summary: \"${summary.shown}\""
        case Article.Summary.Lack.Short(chars, summary) => s"only ${chars.shown} chars: \"${summary.shown}\""
    case Audit.Detail.Unpaired(found)  => CritiqueControllers.hit(found).line.shown
    case Audit.Detail.Formatted(issue) => wording.line(issue).shown

object AuditControllers:
  trait Wording:
    def line(issue: Format.Issue): Wire.Detail

  type Line = Line.T
  object Line extends Newtype[String, Pure]:
    private[articles] def of(text: String): Line = carry(text)

  private def applied(fixed: Audit.Fixed): Line = fixed match
    case Audit.Fixed.Paired(citations, articles) =>
      Line.of(
        s"article-critique-pairing: ${citations.shown} citation(s) added to the paragraphs that name them, " +
          s"in ${articles.shown} article(s)"
      )

  private def domain(rule: Wire.Rule): Audit.Rule = rule match
    case Wire.Rule.DanglingArticleLinks    => Audit.Rule.DanglingArticleLinks
    case Wire.Rule.ArticleFiller           => Audit.Rule.ArticleFiller
    case Wire.Rule.ArticleUncitedParagraph => Audit.Rule.ArticleUncitedParagraph
    case Wire.Rule.ArticleThinSummary      => Audit.Rule.ArticleThinSummary
    case Wire.Rule.ArticleCritiquePairing  => Audit.Rule.ArticleCritiquePairing
    case Wire.Rule.ArticleMarkdown         => Audit.Rule.ArticleMarkdown

  private def wire(rule: Audit.Rule): Wire.Rule = rule match
    case Audit.Rule.DanglingArticleLinks    => Wire.Rule.DanglingArticleLinks
    case Audit.Rule.ArticleFiller           => Wire.Rule.ArticleFiller
    case Audit.Rule.ArticleUncitedParagraph => Wire.Rule.ArticleUncitedParagraph
    case Audit.Rule.ArticleThinSummary      => Wire.Rule.ArticleThinSummary
    case Audit.Rule.ArticleCritiquePairing  => Wire.Rule.ArticleCritiquePairing
    case Audit.Rule.ArticleMarkdown         => Wire.Rule.ArticleMarkdown
