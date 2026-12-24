package com.histmersion
package domain.library.checks

import api.library.checks.Check as WireCheck
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import util.data.checks.{Checks, Fixed, LintReport, Rule}
import util.data.registry.Contribution

final class LibraryChecks(checks: CheckService, placements: PlacementChecks, sourcePlaces: SourcePlacesChecks)
    extends Checks:
  private val controllers: CheckControllers = CheckControllers(checks)

  def owner: Contribution.Owner = Contribution.Owner("library")

  def served: Vector[Rule.Name] =
    Check.Rule.all.map(LibraryChecks.named) ++ placements.served ++ sourcePlaces.served

  def report(rules: Vector[Rule.Name], limit: LintReport.Limit)(using
      Granted.LibraryRead,
      Granted.ResearchRead,
      Granted.CatalogueRead,
      Granted.MediaRead
  ): Either[Problems, Vector[LintReport]] =
    val asked = Check.Rule.all.filter(rule => rules.contains(LibraryChecks.named(rule)))
    for
      own <- controllers
        .reports(asked, WireCheck.Limit.lift.carried(limit))
        .map(found => asked.zip(found).map((rule, wire) => LibraryChecks.reported(LibraryChecks.named(rule), wire)))
      placed <- placements.report(rules, limit)
      current <- sourcePlaces.report(rules, limit)
    yield own ++ placed ++ current

  def fix(rule: Rule.Name)(using Granted.LintFix): Either[Problems, Fixed] =
    if placements.served.contains(rule) then placements.fix(rule)
    else if sourcePlaces.served.contains(rule) then sourcePlaces.fix(rule)
    else if rule == LibraryChecks.named(Check.Rule.UnresolvedShortCitekeys) then
      checks.resolve.map(resolved =>
        Fixed(
          applied = Vector(Fixed.Line.lift.carried(CheckControllers.resolvedLine(resolved))),
          tallies = Vector(Fixed.Tally(Fixed.Counter.EdgesResolved, Fixed.Count.lift.carried(resolved)))
        )
      )
    else if rule == LibraryChecks.named(Check.Rule.StaleChunks) then
      checks.reindex.map(reindexed =>
        Fixed(
          applied = Vector(Fixed.Line.lift.carried(CheckControllers.reindexedLine(reindexed))),
          tallies = Vector(
            Fixed.Tally(Fixed.Counter.SourcesReindexed, Fixed.Count.lift.carried(reindexed.sources)),
            Fixed.Tally(Fixed.Counter.ChunksWritten, Fixed.Count.lift.carried(reindexed.chunks)),
            Fixed.Tally(Fixed.Counter.Remaining, Fixed.Count.lift.carried(reindexed.remaining))
          )
        )
      )
    else Right(Fixed.none)

object LibraryChecks:
  def named(rule: Check.Rule): Rule.Name = rule match
    case Check.Rule.DanglingEdges           => Rule.Name("dangling-edges")
    case Check.Rule.UnresolvedShortCitekeys => Rule.Name("unresolved-short-citekeys")
    case Check.Rule.NoFindings              => Rule.Name("no-findings")
    case Check.Rule.NoPeriod                => Rule.Name("no-period")
    case Check.Rule.NoRegions               => Rule.Name("no-regions")
    case Check.Rule.EmptySummary            => Rule.Name("empty-summary")
    case Check.Rule.UnassessedStatus        => Rule.Name("unassessed-status")
    case Check.Rule.DuplicateDoi            => Rule.Name("duplicate-doi")
    case Check.Rule.DuplicateSha256         => Rule.Name("duplicate-sha256")
    case Check.Rule.OrphanSources           => Rule.Name("orphan-sources")
    case Check.Rule.StaleChunks             => Rule.Name("stale-chunks")
    case Check.Rule.UndatedFindings         => Rule.Name("undated-findings")
    case Check.Rule.UnlocatedFindings       => Rule.Name("unlocated-findings")
    case Check.Rule.LegacyFigureLinks       => Rule.Name("legacy-figure-links")
    case Check.Rule.NonCanonicalTag         => Rule.Name("non-canonical-tag")
    case Check.Rule.MissingYear             => Rule.Name("missing-year")
    case Check.Rule.YearCitekeyMismatch     => Rule.Name("year-citekey-mismatch")
    case Check.Rule.AuthorPipe              => Rule.Name("author-pipe")
    case Check.Rule.SupersededWithoutEdge   => Rule.Name("superseded-without-edge")
    case Check.Rule.NoteMarkdown            => Rule.Name("note-markdown")

  private def reported(rule: Rule.Name, wire: WireCheck): LintReport =
    LintReport(
      rule = rule,
      description = LintReport.Description.lift.carried(wire.description),
      count = LintReport.Count.lift.carried(wire.count),
      items = wire.items.map(item =>
        LintReport.Item(LintReport.Target.lift.carried(item.citekey), LintReport.Detail.lift.carried(item.detail))
      )
    )
