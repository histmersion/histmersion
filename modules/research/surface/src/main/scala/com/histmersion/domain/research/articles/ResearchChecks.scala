package com.histmersion
package domain.research.articles

import api.research.articles.Audit as Wire
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import util.data.checks.{Checks, Fixed, LintReport, Rule}
import util.data.registry.Contribution

final class ResearchChecks(audits: AuditControllers) extends Checks:
  def owner: Contribution.Owner = Contribution.Owner("research")

  def served: Vector[Rule.Name] = ResearchChecks.rules.map(ResearchChecks.named)

  def report(rules: Vector[Rule.Name], limit: LintReport.Limit)(using
      Granted.LibraryRead,
      Granted.ResearchRead,
      Granted.CatalogueRead,
      Granted.MediaRead
  ): Either[Problems, Vector[LintReport]] =
    val asked = ResearchChecks.rules.filter(rule => rules.contains(ResearchChecks.named(rule)))
    audits
      .reports(asked, Wire.Limit.lift.carried(limit))
      .map(found => asked.zip(found).map((rule, wire) => ResearchChecks.reported(ResearchChecks.named(rule), wire)))

  def fix(rule: Rule.Name)(using
      Granted.LibraryWrite,
      Granted.ResearchWrite,
      Granted.CatalogueWrite
  ): Either[Problems, Fixed] =
    val asked = ResearchChecks.rules.filter(known => ResearchChecks.named(known) == rule)
    if asked.isEmpty then Right(Fixed.none)
    else
      audits
        .fix(asked)
        .map(done => Fixed(applied = done.applied.map(Fixed.Line.lift.carried(_)), tallies = Vector.empty))

object ResearchChecks:
  private def rules: Vector[Wire.Rule] = Wire.Rule.values.toVector

  def named(rule: Wire.Rule): Rule.Name = rule match
    case Wire.Rule.DanglingArticleLinks    => Rule.Name("dangling-article-links")
    case Wire.Rule.ArticleFiller           => Rule.Name("article-filler")
    case Wire.Rule.ArticleUncitedParagraph => Rule.Name("article-uncited-paragraph")
    case Wire.Rule.ArticleThinSummary      => Rule.Name("article-thin-summary")
    case Wire.Rule.ArticleCritiquePairing  => Rule.Name("article-critique-pairing")
    case Wire.Rule.ArticleMarkdown         => Rule.Name("article-markdown")

  private def reported(rule: Rule.Name, wire: Wire): LintReport =
    LintReport(
      rule = rule,
      description = LintReport.Description.lift.carried(wire.description),
      count = LintReport.Count.lift.carried(wire.count),
      items = wire.items.map(item =>
        LintReport.Item(LintReport.Target.lift.carried(item.citekey), LintReport.Detail.lift.carried(item.detail))
      )
    )
