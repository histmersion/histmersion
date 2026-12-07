package com.histmersion.domain.library.checks

import com.histmersion.domain.library.Citekey
import com.histmersion.domain.library.checks.Check.{Count, Detail, Item, Rule, Scanned, Suggestions, Text}
import com.histmersion.domain.library.citations.Edge
import com.histmersion.domain.library.findings.Finding
import com.histmersion.domain.library.formatting.Format
import com.histmersion.domain.library.sources.Source
import scala.annotation.tailrec

final case class Shelf(
    sources: Vector[Source],
    findings: Vector[Finding],
    edges: Vector[Edge],
    parked: Vector[Edge.Unresolved],
    scans: Vector[Scanned]
):
  def found(rule: Rule, suggestions: Suggestions, parser: Format.Parser): Vector[Item] = rule match
    case Rule.DanglingEdges           => dangling(suggestions)
    case Rule.UnresolvedShortCitekeys => short(suggestions)
    case Rule.NoFindings              =>
      val found = findings.map(_.citekey).toSet
      titled(source => !found.contains(source.citekey))
    case Rule.NoPeriod         => titled(_.period.isEmpty)
    case Rule.NoRegions        => titled(_.regions.isEmpty)
    case Rule.EmptySummary     => titled(source => Text.blank(source.summary))
    case Rule.UnassessedStatus => titled(_.status == Source.Status.Unassessed)
    case Rule.DuplicateDoi     =>
      duplicates(
        Check.Field.Doi,
        sources.flatMap(source => source.doi.flatMap(doi => Text.key(doi)).map(source.citekey -> _))
      )
    case Rule.DuplicateSha256 =>
      duplicates(
        Check.Field.Sha256,
        sources.flatMap(source => source.sha256.flatMap(sha256 => Text.key(sha256)).map(source.citekey -> _))
      )
    case Rule.OrphanSources =>
      val touched = links.map(_.from).toSet ++ edges.map(_.to)
      titled(source => !touched.contains(source.citekey))
    case Rule.StaleChunks =>
      unindexed.map(scanned => Item(scanned.citekey, Detail.Unindexed(scanned.chars)))
    case Rule.UndatedFindings   => claimed(_.period.isEmpty)
    case Rule.UnlocatedFindings => claimed(finding => finding.point.isEmpty && Text.blankRegion(finding.region))
    case Rule.LegacyFigureLinks =>
      scans
        .filter(_.figures.size > 0)
        .sortBy(_.citekey)
        .map(scanned => Item(scanned.citekey, Detail.Figures(scanned.figures)))
    case Rule.NonCanonicalTag =>
      ordered
        .flatMap(source =>
          source.tags
            .filterNot(Text.canonical)
            .sortBy(tag => Text.order(tag))
            .map(tag => Item(source.citekey, Detail.Tagged(tag, Text.normalised(tag))))
        )
    case Rule.MissingYear         => titled(_.year.isEmpty)
    case Rule.YearCitekeyMismatch =>
      ordered.flatMap(source =>
        for
          stored <- source.year
          written <- Text.yearIn(source.citekey)
          if Text.differs(written, stored)
        yield Item(source.citekey, Detail.Mismatch(written, stored))
      )
    case Rule.AuthorPipe =>
      ordered.flatMap(source =>
        source.authors
          .filter(Text.piped)
          .sortBy(author => Text.order(author))
          .map(author => Item(source.citekey, Detail.Piped(author)))
      )
    case Rule.SupersededWithoutEdge =>
      val superseding = links.filter(_.kind == Edge.Kind.SupersededBy).map(_.from).toSet
      titled(source => source.status == Source.Status.Superseded && !superseding.contains(source.citekey))

    case Rule.NoteMarkdown =>
      ordered.flatMap(source =>
        Format.source(source, parser, Format.Context.source).map(issue => Item(source.citekey, Detail.Formatted(issue)))
      )

  def unindexed: Vector[Scanned] =
    scans.filter(scanned => scanned.chars.size > 0 && scanned.chunks.size == 0).sortBy(_.citekey)

  private def ordered: Vector[Source] = sources.sortBy(_.citekey)

  private def titled(chosen: Source => Boolean): Vector[Item] =
    ordered.filter(chosen).map(source => Item(source.citekey, Detail.Titled(source.title)))

  private def claimed(chosen: Finding => Boolean): Vector[Item] =
    findings
      .filter(chosen)
      .sortBy(finding => (finding.citekey, Text.order(finding.id)))
      .map(finding => Item(finding.citekey, Detail.Claimed(finding.id, finding.claim)))

  private def links: Vector[Shelf.Link] =
    edges.map(edge => Shelf.Link(edge.from, Edge.Name.of(edge.to), edge.kind)) ++
      parked.map(edge => Shelf.Link(edge.from, edge.to, edge.kind))

  private def citekeys: Vector[Citekey] = ordered.map(_.citekey)

  private def unstored: Vector[Shelf.Link] =
    val stored = Text.stored(citekeys)
    links.distinct.filterNot(link => Text.isStored(link.to, stored))

  private def dangling(suggestions: Suggestions): Vector[Item] =
    unstored
      .sortBy(link => (Text.form(link.to).ordinal, link.from, link.kind, Text.order(link.to)))
      .map(link =>
        Item(
          link.from,
          Detail.Dangling(
            kind = link.kind,
            target = link.to,
            form = Text.form(link.to),
            closest = Text.closest(link.to, citekeys, suggestions)
          )
        )
      )

  private def short(suggestions: Suggestions): Vector[Item] =
    unstored
      .flatMap(link =>
        Text.continuing(link.to, citekeys) match
          case Vector()   => None
          case Vector(to) => Some(Item(link.from, Detail.Resolves(link.kind, link.to, to)))
          case near       =>
            val shown = near.take(suggestions.most)
            Some(
              Item(link.from, Detail.Ambiguous(link.kind, link.to, shown, Count.of(near.size - shown.size)))
            )
      )
      .sortBy(item =>
        item.detail match
          case Detail.Resolves(kind, target, _)     => (item.citekey, kind, Text.order(target))
          case Detail.Ambiguous(kind, target, _, _) => (item.citekey, kind, Text.order(target))
          case _                                    => (item.citekey, Edge.Kind.Cites, "")
      )

  private def duplicates(field: Check.Field, keyed: Vector[(Citekey, Text)]): Vector[Item] =
    keyed
      .groupBy((_, key) => key)
      .toVector
      .map((key: Text, rows: Vector[(Citekey, Text)]) => key -> rows.map((citekey, _) => citekey).distinct.sorted)
      .filter((_: Text, shared: Vector[Citekey]) => shared.sizeIs > 1)
      .sortBy((key: Text, _: Vector[Citekey]) => Text.order(key))
      .flatMap((key: Text, shared: Vector[Citekey]) =>
        shared.map(citekey => Item(citekey, Detail.Duplicate(field, key, shared.filterNot(_ == citekey))))
      )

object Shelf:
  final case class Link(from: Citekey, to: Edge.Name, kind: Edge.Kind)

  def budgeted(stale: Vector[Scanned], budget: Check.Budget): Vector[Scanned] =
    @tailrec def taken(rest: List[Scanned], spent: Long, chosen: Vector[Scanned]): Vector[Scanned] = rest match
      case next :: more if spent + next.chars.size.toLong <= budget.chars =>
        taken(more, spent + next.chars.size.toLong, chosen :+ next)
      case _ => chosen
    val fitting = taken(stale.toList, 0L, Vector.empty)
    if fitting.isEmpty then stale.take(1) else fitting
