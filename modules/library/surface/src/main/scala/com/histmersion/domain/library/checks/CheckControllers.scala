package com.histmersion
package domain.library.checks

import api.library.Citekey as WireCitekey
import api.library.checks.Check as WireCheck
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.library.citations.Edge
import domain.library.formatting.FormatWording
import kernel.Newtype
import kernel.boundary.text.Show.shown

import io.github.iltotore.iron.constraint.any.Pure

final class CheckControllers(checks: CheckService):
  import CheckControllers.*

  def reports(limit: WireCheck.Limit): Either[Problems, Vector[WireCheck]] = reports(Check.Rule.all, limit)

  def reports(rules: Vector[Check.Rule], limit: WireCheck.Limit): Either[Problems, Vector[WireCheck]] =
    checks.report(rules).map(_.map(check => reported(check, limit)))

  def fix(using Granted.LibraryWrite): Either[Problems, WireCheck.Fixed] =
    checks.fix.map { fixed =>
      val reindexed = fixed.reindexed
      WireCheck.Fixed(
        applied = Vector(
          WireCheck.Applied.lift.carried(resolvedLine(fixed.resolved)),
          WireCheck.Applied.lift.carried(reindexedLine(reindexed))
        ),
        edgesResolved = WireCheck.Count.lift.carried(fixed.resolved),
        sourcesReindexed = WireCheck.Count.lift.carried(reindexed.sources),
        chunksWritten = WireCheck.Count.lift.carried(reindexed.chunks),
        remaining = WireCheck.Count.lift.carried(reindexed.remaining)
      )
    }

object CheckControllers:
  private def reported(check: Check, limit: WireCheck.Limit): WireCheck =
    val rule = wire(check.rule)
    WireCheck(
      rule = rule,
      description = rule.description,
      count = WireCheck.Count.lift.carried(Check.Count.of(check.items.size)),
      items = check.items
        .take(Check.Count.lift.carried(limit).size.max(0))
        .map(item =>
          WireCheck.Item(
            citekey = WireCitekey.lift.carried(item.citekey),
            detail = WireCheck.Detail.lift.carried(written(item.detail))
          )
        )
    )

  type Line = Line.T
  object Line extends Newtype[String, Pure]:
    private[checks] def of(text: String): Line = carry(text)

  def resolvedLine(resolved: Edge.Count): Line = Line.of(s"resolve-edges: ${resolved.shown} edge target(s) rewritten")

  def reindexedLine(reindexed: Check.Reindexed): Line =
    val left = if reindexed.remaining.size == 0 then "" else s", ${reindexed.remaining.shown} still stale"
    Line.of(s"reindex: ${reindexed.sources.shown} source(s) → ${reindexed.chunks.shown} chunk(s)$left")

  private def listed(citekeys: Vector[Citekey]): String = citekeys.map(_.shown).mkString(", ")

  private def head(text: String, most: Int): String =
    val codePoints = text.codePoints().limit(most.toLong).toArray
    String(codePoints, 0, codePoints.length)

  def written(detail: Check.Detail): Line = Line.of(text(detail))

  private def text(detail: Check.Detail): String = detail match
    case Check.Detail.Titled(title)                         => head(title.shown, 80)
    case Check.Detail.Dangling(kind, target, form, closest) =>
      val what = form match
        case Check.Form.CitekeyShaped => "no such source"
        case Check.Form.Concept       => "no such source — looks like a concept/article link, not a citekey"
      val near = if closest.isEmpty then "" else s" — closest: ${listed(closest)}"
      s"${word(kind)} → ${target.shown} ($what)$near"
    case Check.Detail.Resolves(kind, target, to) =>
      s"${word(kind)} → ${target.shown} resolves to ${to.shown} (fixable: lint --fix)"
    case Check.Detail.Ambiguous(kind, target, between, more) =>
      val rest = if more.size == 0 then "" else s", +${more.shown} more"
      s"${word(kind)} → ${target.shown} ambiguous between ${listed(between)}$rest"
    case Check.Detail.Duplicate(field, key, others) =>
      val label = field match
        case Check.Field.Doi    => "doi"
        case Check.Field.Sha256 => "sha256"
      s"$label ${key.shown} — also on ${listed(others)}"
    case Check.Detail.Unindexed(chars)          => s"body of ${chars.shown} chars, 0 chunks"
    case Check.Detail.Claimed(id, claim)        => s"${id.shown} — ${head(claim.shown, 70)}"
    case Check.Detail.Figures(links)            => s"${links.shown} figure link(s) still on a figures/ path"
    case Check.Detail.Tagged(tag, canonical)    => s"tag '${tag.shown}' → '${canonical.shown}'"
    case Check.Detail.Mismatch(written, stored) =>
      s"citekey has ${written.shown} but stored year is ${stored.shown}"
    case Check.Detail.Formatted(issue) => FormatWording.line(issue).shown
    case Check.Detail.Piped(author)    => s"author '${author.shown}'"

  private def word(kind: Edge.Kind): String = kind match
    case Edge.Kind.Challenges      => "challenges"
    case Edge.Kind.Cites           => "cites"
    case Edge.Kind.CompilationOf   => "compilation_of"
    case Edge.Kind.Confirms        => "confirms"
    case Edge.Kind.FoundationalFor => "foundational_for"
    case Edge.Kind.References      => "references"
    case Edge.Kind.Refutes         => "refutes"
    case Edge.Kind.ReviewOf        => "review_of"
    case Edge.Kind.SupersededBy    => "superseded_by"
    case Edge.Kind.Supersedes      => "supersedes"
    case Edge.Kind.Updates         => "updates"
    case Edge.Kind.Verifies        => "verifies"

  private def wire(rule: Check.Rule): WireCheck.Rule = rule match
    case Check.Rule.DanglingEdges           => WireCheck.Rule.DanglingEdges
    case Check.Rule.UnresolvedShortCitekeys => WireCheck.Rule.UnresolvedShortCitekeys
    case Check.Rule.NoFindings              => WireCheck.Rule.NoFindings
    case Check.Rule.NoPeriod                => WireCheck.Rule.NoPeriod
    case Check.Rule.NoRegions               => WireCheck.Rule.NoRegions
    case Check.Rule.EmptySummary            => WireCheck.Rule.EmptySummary
    case Check.Rule.UnassessedStatus        => WireCheck.Rule.UnassessedStatus
    case Check.Rule.DuplicateDoi            => WireCheck.Rule.DuplicateDoi
    case Check.Rule.DuplicateSha256         => WireCheck.Rule.DuplicateSha256
    case Check.Rule.OrphanSources           => WireCheck.Rule.OrphanSources
    case Check.Rule.StaleChunks             => WireCheck.Rule.StaleChunks
    case Check.Rule.UndatedFindings         => WireCheck.Rule.UndatedFindings
    case Check.Rule.UnlocatedFindings       => WireCheck.Rule.UnlocatedFindings
    case Check.Rule.LegacyFigureLinks       => WireCheck.Rule.LegacyFigureLinks
    case Check.Rule.NonCanonicalTag         => WireCheck.Rule.NonCanonicalTag
    case Check.Rule.MissingYear             => WireCheck.Rule.MissingYear
    case Check.Rule.YearCitekeyMismatch     => WireCheck.Rule.YearCitekeyMismatch
    case Check.Rule.AuthorPipe              => WireCheck.Rule.AuthorPipe
    case Check.Rule.SupersededWithoutEdge   => WireCheck.Rule.SupersededWithoutEdge
    case Check.Rule.NoteMarkdown            => WireCheck.Rule.NoteMarkdown
