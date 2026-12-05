package com.histmersion.domain.library.search

import com.histmersion.domain.catalogue.places.{Place, PlaceScopeService}
import com.histmersion.domain.kernel.database.Transactor
import com.histmersion.domain.kernel.paging.Paging
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.domain.kernel.time.{Period, Year}
import com.histmersion.domain.library.{Citekey, LibraryState}
import com.histmersion.domain.library.findings.Finding
import com.histmersion.domain.library.sources.{Body, Source}
import com.histmersion.kernel.{Newtype, Words}
import java.util.concurrent.atomic.AtomicReference

trait SearchService:
  def sources(asked: Filter, page: Paging): Either[Problems, Search.Found]

object SearchService:
  final case class Site(places: PlaceScopeService, snippet: Search.SnippetWords)

  def apply(transactor: Transactor, repository: Search.Repository, site: Site): SearchService =
    Implementation(transactor = transactor, repository = repository, site = site)

  private def scoped(places: PlaceScopeService, filter: Filter): Either[Problems, Search.Scope] =
    val period = for
      lower <- filter.span.lower
      upper <- filter.span.upper
      span <- Period.from(start = lower, end = upper).toOption
    yield span
    for
      reached <- places.scopeOf(filter.places.map(Place.Id.lift.carried(_)), period)
      words = filter.places.filter(word => reached.within(Place.Id.lift.carried(word)).isEmpty)
      named <- places.named(words.map(Place.Name.lift.carried(_)))
    yield Search.Scope(
      filter.places.flatMap { word =>
        val id = Place.Id.lift.carried(word)
        reached.within(id) match
          case Some(ids) =>
            Some(
              word -> Search.Reach.Within(
                label = reached.labelOf(id).getOrElse(Place.Label.lift.carried(word)),
                ids = ids
              )
            )
          case None => named.get(Place.Name.lift.carried(word)).map(ids => word -> Search.Reach.Named(ids))
      }.toMap
    )

  final private class Implementation(transactor: Transactor, repository: Search.Repository, site: Site)
      extends SearchService:
    def sources(asked: Filter, page: Paging): Either[Problems, Search.Found] =
      val normal = Filter.normalised(asked)
      for
        scope <- scoped(site.places, normal)
        rows <- transactor.read(repository.sources(normal, scope, page, site.snippet))
        placed <-
          if normal.findingCriteria && rows.items.nonEmpty then
            transactor.read(repository.findings(rows.items.map(_.source.citekey)))
          else Right(Vector.empty)
        shown = Search.relevant(wanted = asked, placed = placed, scope = scope)
        labelled <- site.places.labelled(shown.flatMap(_.places).distinct)
      yield Search.found(wanted = asked, rows = rows, placed = shown, labelled = labelled, scope = scope, page = page)

  final class InMemory(state: AtomicReference[LibraryState], placed: AtomicReference[Vector[Search.Placed]], site: Site)
      extends SearchService:
    def sources(asked: Filter, page: Paging): Either[Problems, Search.Found] =
      val normal = Filter.normalised(asked)
      val library = state.get()
      val links = placed.get()
      for
        scope <- scoped(site.places, normal)
        chosen = library.sources.values.toVector
          .map(source => Search.Row(source = source, text = text(library, source, normal)))
          .filter(row => selects(normal, scope, row, library, links))
          .sorted(using order(normal.sort))
        rows = page.of(chosen)
        listed = rows.items.map(_.source.citekey).toSet
        shown = Search.relevant(
          wanted = asked,
          placed = links.filter(link => listed.contains(link.finding.citekey)),
          scope = scope
        )
        labelled <- site.places.labelled(shown.flatMap(_.places).distinct)
      yield Search.found(wanted = asked, rows = rows, placed = shown, labelled = labelled, scope = scope, page = page)

    private def text(library: LibraryState, source: Source, filter: Filter): Search.Text =
      val chunks = library.bodies
        .get(source.citekey)
        .orElse(library.scans.get(source.citekey).map(Body.whole))
        .fold(Vector.empty[Body.Chunk])(_.chunks)
      filter.words.map(_.terms) match
        case Some(terms)
            if chunks.exists(chunk =>
              terms.foundAcross(chunk.heading.map(Words.text(_)).toVector :+ Words.text(chunk.text))
            ) =>
          Search.Text.Matched(snippet = None, heading = None)
        case Some(_) | None => Search.Text.Unmatched

    private def selects(
        filter: Filter,
        scope: Search.Scope,
        row: Search.Row,
        library: LibraryState,
        links: Vector[Search.Placed]
    ): Boolean =
      val source = row.source
      val findings = library.findings.filter(_.citekey == source.citekey)
      val placesOf = links.filter(_.finding.citekey == source.citekey).flatMap(_.places)
      filter.words
        .map(_.terms)
        .forall(terms =>
          terms.foundAcross(Vector(Words.text(source.title)) ++ source.summary.map(Words.text(_))) ||
            row.text != Search.Text.Unmatched
        ) &&
      filter.title.forall(part => contains(Vector(source.title), part)) &&
      filter.tags.forall(tag => source.tags.exists(same(_, tag)) || findings.exists(_.tags.exists(same(_, tag)))) &&
      (filter.authors.isEmpty || filter.authors.exists(part => contains(source.authors, part))) &&
      (filter.places.isEmpty || filter.places.exists(word => atPlace(word, scope, source, findings, placesOf))) &&
      filter.topics.forall(topic => source.topics.exists(same(_, topic))) &&
      (filter.statuses.isEmpty || filter.statuses.contains(source.status)) &&
      filter.years.admits(source.year) &&
      (!filter.span.bounded || source.period.exists(filter.span.meets) ||
        findings.exists(_.period.exists(filter.span.meets))) &&
      filter.box.forall(box => findings.exists(_.point.exists(box.holds)))

    private def atPlace(
        word: Filter.PlaceWord,
        scope: Search.Scope,
        source: Source,
        findings: Vector[Finding],
        placesOf: Vector[Place.Id]
    ): Boolean = scope.places.get(word) match
      case Some(Search.Reach.Within(_, ids)) => placesOf.exists(ids.contains)
      case Some(Search.Reach.Named(ids))     =>
        named(word, source, findings) || placesOf.exists(ids.contains)
      case None => named(word, source, findings)

    private def named(word: Filter.PlaceWord, source: Source, findings: Vector[Finding]): Boolean =
      contains(source.regions, word) || contains(findings.flatMap(_.region), word)

    private def contains[A, Q](texts: Vector[A], part: Q)(using
        Newtype.Lift[A, String, ?],
        Newtype.Lift[Q, String, ?]
    ): Boolean = Words.whole(part).found(texts)(text => Vector(Words.text(text))).nonEmpty

    private def same[A, B](one: A, other: B)(using Newtype.Lift[A, String, ?], Newtype.Lift[B, String, ?]): Boolean =
      Ordering[Words.Text].equiv(Words.text(one), Words.text(other))

    private def order(sort: Filter.Sort): Ordering[Search.Row] =
      val byCitekey = Ordering.by[Search.Row, Citekey](_.source.citekey)
      val primary: Ordering[Search.Row] = sort match
        case Filter.Sort.Relevance | Filter.Sort.Cited =>
          Ordering.by[Search.Row, Option[Source.Count]](_.source.citedBy)(using last(Ordering[Source.Count].reverse))
        case Filter.Sort.PeriodStart =>
          Ordering.by[Search.Row, Option[Year]](_.source.period.map(_.start))(using last(Ordering[Year]))
        case Filter.Sort.Newest =>
          Ordering.by[Search.Row, Option[Year]](_.source.year)(using last(Ordering[Year].reverse))
        case Filter.Sort.Oldest =>
          Ordering.by[Search.Row, Option[Year]](_.source.year)(using last(Ordering[Year]))
        case Filter.Sort.Title => Ordering.by[Search.Row, Words.Text](row => Words.text(row.source.title))
      primary.orElse(byCitekey)

    private def last[A](present: Ordering[A]): Ordering[Option[A]] = new Ordering[Option[A]]:
      def compare(one: Option[A], other: Option[A]): Int = (one, other) match
        case (Some(left), Some(right)) => present.compare(left, right)
        case (Some(_), None)           => -1
        case (None, Some(_))           => 1
        case (None, None)              => 0
