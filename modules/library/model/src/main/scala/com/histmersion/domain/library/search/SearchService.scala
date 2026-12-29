package com.histmersion
package domain.library.search

import domain.catalogue.places.{Place, PlaceScopeService}
import domain.kernel.database.Transactor
import domain.kernel.paging.Paging
import domain.kernel.problem.Problems
import domain.kernel.time.{Period, Year}
import domain.library.{Citekey, LibraryState}
import domain.library.findings.Finding
import domain.library.sources.{Body, Source}
import kernel.{Newtype, Words}
import util.database.SharedState
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*

import java.util.concurrent.atomic.AtomicReference

trait SearchService:
  def sources(asked: Filter, page: Paging): Either[Problems, Search.Found]
  def selection(asked: Filter, most: Search.Selection.Most): Either[Problems, Search.Selection]
  def membership(asked: Filter, citekeys: Set[Citekey]): Either[Problems, Search.Membership]
  def spots(asked: Filter, page: Paging): Either[Problems, Paging.Paged[Spot]]
  def facets(asked: Facet.Asked): Either[Problems, Vector[Facet]]
  def histogram(asked: Histogram.Asked, limits: Histogram.Limits): Either[Problems, Histogram]

object SearchService:
  final case class Site(places: PlaceScopeService, snippet: Search.SnippetWords, goals: Search.Goals)

  private trait Read:
    def spans(filter: Filter, scope: Search.Scope): Either[Problems, Vector[Histogram.Span]]
    def located(
        unit: Histogram.Unit,
        filter: Filter,
        scope: Search.Scope,
        places: Tree.Places
    ): Either[Problems, Tree.Located]
    def undated(unit: Histogram.Unit, filter: Filter, scope: Search.Scope): Either[Problems, Histogram.Count]

  private def located(
      places: PlaceScopeService,
      listed: Tree.Places,
      rows: Vector[Tree.Row]
  ): Either[Problems, Tree.Located] = listed match
    case Tree.Places.Listed  => places.gazetteer(rows.flatMap(_.places).distinct).map(Tree.Located(rows, _))
    case Tree.Places.Omitted => Right(Tree.Located(rows, Place.Gazetteer.empty))

  private def histogrammed(
      asked: Histogram.Asked,
      limits: Histogram.Limits,
      site: Site,
      read: Read
  ): Either[Problems, Histogram] =
    val (from, to) = Histogram.window(asked.filter.span, limits)
    val width = Histogram.Width.chosen(asked.width).getOrElse(Histogram.Width.fitting(from = from, to = to))
    val normal = Filter.normalised(asked.filter.spanning(Filter.Bounds(lower = Some(from), upper = Some(to))))
    val shape = Tree.Shape(
      depth = Histogram.Depth.chosen(asked.depth, limits.depth),
      samples = Histogram.Samples.chosen(asked.samples, limits.samples)
    )
    for
      bins <- Histogram
        .bins(from = from, to = to, width = width, limits = limits)
        .left
        .map(refusal => NonEmptyVector.one(refusal))
      scope <- scoped(site, normal, Naming.ByName)
      found <- if asked.grouping.barred then read.spans(normal, scope) else Right(Vector.empty)
      undated <- read.undated(asked.unit, normal.spanning(Filter.Bounds.open), scope)
      tree <-
        if asked.treeless then Right(Tree.empty)
        else
          read
            .located(asked.unit, normal, scope, Tree.Places.of(asked.grouping))
            .map(located =>
              Tree.grown(
                grouping = asked.grouping,
                asOf = asked.asOf,
                window = Tree.Window(from = from, to = to),
                shape = shape,
                rows = located.rows,
                gazetteer = located.gazetteer,
                root = Tree.rooted(normal, scope)
              )
            )
    yield Histogram(
      from = from,
      to = to,
      width = width,
      bins = if asked.grouping.barred then Histogram.counted(found, bins, asked.unit) else Vector.empty,
      unit = asked.unit,
      grouping = asked.grouping,
      depth = shape.depth,
      tree = tree,
      undated = undated
    )

  private def gazetteered(
      places: PlaceScopeService,
      field: Facet.Field,
      counted: Vector[Facet.Counted]
  ): Either[Problems, Vector[Facet]] = field match
    case Facet.Field.Places =>
      places
        .called(counted.map(one => Place.Name.Value.lift.carried(one.value)))
        .map(called =>
          counted.map(one =>
            Facet(value = one.value, count = one.count, place = called.get(Place.Name.Value.lift.carried(one.value)))
          )
        )
    case Facet.Field.Tags | Facet.Field.Authors | Facet.Field.Topics | Facet.Field.Status | Facet.Field.Provenance =>
      Right(counted.map(one => Facet(value = one.value, count = one.count, place = None)))

  def apply(transactor: Transactor, repository: Search.Repository, site: Site): SearchService =
    Implementation(transactor = transactor, repository = repository, site = site)

  private enum Naming derives CanEqual:
    case ByName, ByRegionOnly

  private def scoped(site: Site, filter: Filter, naming: Naming): Either[Problems, Search.Scope] =
    val places = site.places
    val period = for
      lower <- filter.span.lower
      upper <- filter.span.upper
      span <- Period.from(start = lower, end = upper).toOption
    yield span
    for
      reached <- places.scopeOf(filter.places.map(Place.Id.lift.carried(_)), period)
      words = filter.places.filter(word => reached.within(Place.Id.lift.carried(word)).isEmpty)
      named <- naming match
        case Naming.ByName       => places.named(words.map(Place.Name.Value.lift.carried(_)))
        case Naming.ByRegionOnly => Right(Map.empty[Place.Name.Value, Vector[Place.Id]])
      restricted <- site.goals.restriction(filter.goal)
    yield Search.Scope(
      linked = restricted,
      places = filter.places.flatMap { word =>
        val id = Place.Id.lift.carried(word)
        reached.within(id) match
          case Some(ids) =>
            Some(
              word -> Search.Reach.Within(
                label = reached.labelOf(id).getOrElse(Place.Label.lift.carried(word)),
                ids = ids
              )
            )
          case None => named.get(Place.Name.Value.lift.carried(word)).map(ids => word -> Search.Reach.Named(ids))
      }.toMap
    )

  final private class Remembered:
    private val chunks: AtomicReference[Map[(Filter.Words, Search.Generation), Vector[Search.Chunk]]] =
      AtomicReference(Map.empty)
    private val facets: AtomicReference[Map[Remembered.Facets, Vector[Facet.Counted]]] = AtomicReference(Map.empty)
    private val indexed: AtomicReference[Option[(Search.Generation, SourcePlaces.Indexed)]] = AtomicReference(None)

    def indexedAt(generation: Search.Generation)(
        read: => Either[Problems, (Search.Generation, SourcePlaces.Indexed)]
    ): Either[Problems, SourcePlaces.Indexed] =
      indexed.get() match
        case Some((held, index)) if held == generation => Right(index)
        case Some(_) | None                            =>
          read.map { (built, index) =>
            indexed.set(Some(built -> index))
            index
          }

    def chunksOf(words: Filter.Words, generation: Search.Generation)(
        read: => Either[Problems, Vector[Search.Chunk]]
    ): Either[Problems, Vector[Search.Chunk]] =
      chunks.get().get((words, generation)) match
        case Some(best) => Right(best)
        case None       =>
          read.map { best =>
            chunks.set(Map((words, generation) -> best))
            best
          }

    def facetsOf(key: Remembered.Facets)(
        read: => Either[Problems, Vector[Facet.Counted]]
    ): Either[Problems, Vector[Facet.Counted]] =
      facets.get().get(key) match
        case Some(all) => Right(all)
        case None      =>
          read.map { all =>
            val _ = facets.updateAndGet(kept => kept.filter((held, _) => held.field != key.field).updated(key, all))
            all
          }

  private object Remembered:
    final case class Facets(field: Facet.Field, filter: Filter, scope: Search.Scope, generation: Search.Generation)

  final private class Implementation(transactor: Transactor, repository: Search.Repository, site: Site)
      extends SearchService:
    private val remembered = Remembered()

    private def read(filter: Filter, scope: Search.Scope): Either[Problems, Search.Scope] =
      filter.words match
        case None        => Right(scope)
        case Some(words) =>
          transactor.read(repository.generation).flatMap(generation => read(words, generation, scope))

    private def read(
        words: Filter.Words,
        generation: Search.Generation,
        scope: Search.Scope
    ): Either[Problems, Search.Scope] =
      remembered
        .chunksOf(words, generation)(transactor.read(repository.chunks(words)))
        .map(best => scope.modify(_.chunks).setTo(Search.Chunks.Read(best)))

    def sources(asked: Filter, page: Paging): Either[Problems, Search.Found] =
      val normal = Filter.normalised(asked)
      for
        named <- scoped(site, normal, Naming.ByName)
        scope <- read(normal, named)
        rows <- transactor.read(repository.sources(normal, scope, page, site.snippet))
        placed <-
          if normal.findingCriteria && rows.items.nonEmpty then
            transactor.read(repository.findings(rows.items.map(_.source.citekey)))
          else Right(Vector.empty)
        shown = Search.relevant(wanted = asked, placed = placed, scope = scope)
        labelled <- site.places.labelled(shown.flatMap(_.places).distinct)
      yield Search.found(wanted = asked, rows = rows, placed = shown, labelled = labelled, scope = scope, page = page)

    def selection(asked: Filter, most: Search.Selection.Most): Either[Problems, Search.Selection] =
      val normal = Filter.normalised(asked)
      for
        named <- scoped(site, normal, Naming.ByName)
        scope <- read(normal, named)
        found <- transactor.read(repository.selection(normal, scope, most))
      yield found

    def membership(asked: Filter, citekeys: Set[Citekey]): Either[Problems, Search.Membership] =
      val normal = Filter.normalised(asked)
      for
        named <- scoped(site, normal, Naming.ByName)
        scope <- read(normal, named)
        found <- transactor.read(repository.membership(normal, scope, citekeys.toVector.sorted))
      yield found

    def spots(asked: Filter, page: Paging): Either[Problems, Paging.Paged[Spot]] =
      val normal = Filter.normalised(asked)
      for
        named <- scoped(site, normal, Naming.ByRegionOnly)
        scope <- read(normal, named)
        found <- transactor.read(repository.spots(normal, scope, page))
      yield found

    def facets(asked: Facet.Asked): Either[Problems, Vector[Facet]] =
      val normal = Filter.normalised(asked.filter)
      for
        named <- scoped(site, normal, Naming.ByName)
        generation <- transactor.read(repository.generation)
        all <- remembered.facetsOf(Remembered.Facets(asked.field, normal, named, generation)) {
          for
            scope <- normal.words.fold[Either[Problems, Search.Scope]](Right(named))(words =>
              read(words, generation, named)
            )
            counted <- transactor.read(repository.facets(asked.field, normal, scope))
          yield counted
        }
        facets <- gazetteered(
          site.places,
          asked.field,
          Facet.narrowed(all, asked.prefix.flatMap(Facet.Prefix.trimmed), asked.size)
        )
      yield facets

    def histogram(asked: Histogram.Asked, limits: Histogram.Limits): Either[Problems, Histogram] =
      histogrammed(
        asked,
        limits,
        site,
        new Read:
          def spans(filter: Filter, scope: Search.Scope): Either[Problems, Vector[Histogram.Span]] =
            read(filter, scope).flatMap(chunked => transactor.read(repository.periods(asked.unit, filter, chunked)))
          def located(
              unit: Histogram.Unit,
              filter: Filter,
              scope: Search.Scope,
              places: Tree.Places
          ): Either[Problems, Tree.Located] =
            read(filter, scope).flatMap(chunked =>
              if SourcePlaces.indexes(unit, filter, places) then
                for
                  held <- indexed
                  rows <- transactor.read(repository.rows(unit, filter, chunked, Tree.Places.Omitted))
                yield held.located(rows)
              else
                transactor
                  .read(repository.rows(unit, filter, chunked, places))
                  .flatMap(rows => SearchService.located(site.places, places, rows))
            )
          def undated(unit: Histogram.Unit, filter: Filter, scope: Search.Scope): Either[Problems, Histogram.Count] =
            read(filter, scope).flatMap(chunked => transactor.read(repository.undated(unit, filter, chunked)))
      )

    private def indexed: Either[Problems, SourcePlaces.Indexed] =
      transactor
        .read(repository.generation)
        .flatMap(generation =>
          remembered.indexedAt(generation)(
            for
              read <- transactor.snapshot(
                for
                  built <- repository.generation
                  links <- repository.links
                yield built -> SourcePlaces.Index.of(links)
              )
              (built, index) = read
              gazetteer <- site.places.gazetteer(index.places)
            yield built -> SourcePlaces.Indexed(index = index, gazetteer = gazetteer)
          )
        )

  final class InMemory(state: SharedState[LibraryState], placed: SharedState[Vector[Search.Placed]], site: Site)
      extends SearchService:
    def sources(asked: Filter, page: Paging): Either[Problems, Search.Found] = {
      val normal = Filter.normalised(asked)
      val library = state.get()
      val links = placed.get()
      for
        scope <- scoped(site, normal, Naming.ByName)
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
    }

    def selection(asked: Filter, most: Search.Selection.Most): Either[Problems, Search.Selection] =
      selected(asked).map(found =>
        Search.Selection(
          total = Paging.first(Paging.Size(1)).of(found).total,
          sources = most.first(found.sortBy(_.citekey))
        )
      )

    def membership(asked: Filter, citekeys: Set[Citekey]): Either[Problems, Search.Membership] =
      selected(asked).map(found =>
        Search.Membership(
          total = Paging.first(Paging.Size(1)).of(found).total,
          members = found.map(_.citekey).filter(citekeys.contains).toSet
        )
      )

    private def selected(asked: Filter): Either[Problems, Vector[Source]] =
      val normal = Filter.normalised(asked)
      val library = state.get()
      val links = placed.get()
      scoped(site, normal, Naming.ByName).map(scope =>
        library.sources.values.toVector
          .map(source => Search.Row(source = source, text = text(library, source, normal)))
          .filter(row => selects(normal, scope, row, library, links))
          .map(_.source)
      )

    def spots(asked: Filter, page: Paging): Either[Problems, Paging.Paged[Spot]] = {
      val normal = Filter.normalised(asked)
      val narrowed = normal.sourceOnly
      val library = state.get()
      val links = placed.get().map(link => link.finding.id -> link.places).toMap
      scoped(site, normal, Naming.ByRegionOnly).map { scope =>
        val reach = scope.places.collect { case (word, Search.Reach.Within(_, ids)) => word -> ids.toSet }
        page.of(
          library.findings
            .flatMap(finding =>
              library.sources
                .get(finding.citekey)
                .filter(source =>
                  selects(narrowed, scope, Search.Row(source, text(library, source, narrowed)), library, Vector.empty)
                )
                .map(source => Spot(finding = finding, source = source))
            )
            .filter(spot => spotted(normal, reach, spot, links.getOrElse(spot.finding.id, Vector.empty)))
            .sorted(using spotOrder)
        )
      }
    }

    def facets(asked: Facet.Asked): Either[Problems, Vector[Facet]] = {
      val normal = Filter.normalised(asked.filter)
      val library = state.get()
      val links = placed.get()
      for
        scope <- scoped(site, normal, Naming.ByName)
        chosen = library.sources.values.toVector
          .map(source => Search.Row(source = source, text = text(library, source, normal)))
          .filter(row => selects(normal, scope, row, library, links))
          .map(_.source)
        kept = chosen.map(_.citekey).toSet
        linked = SourcePlaces.of(links.filter(link => kept.contains(link.finding.citekey)))
        labels <- asked.field match
          case Facet.Field.Places =>
            site.places.labelled(linked.map(_.place).distinct)
          case Facet.Field.Tags | Facet.Field.Authors | Facet.Field.Topics | Facet.Field.Status |
              Facet.Field.Provenance =>
            Right(Vector.empty)
        labelOf = labels.map(place => place.id -> place.label).toMap
        values = chosen.flatMap { source =>
          val findings = library.findings.filter(_.citekey == source.citekey)
          valuesOf(asked.field, source, findings, linked, labelOf).map(value => source.citekey -> value)
        }
        counted = Facet.counted(values, asked.prefix.flatMap(Facet.Prefix.trimmed), asked.size)
        facets <- gazetteered(site.places, asked.field, counted)
      yield facets
    }

    def histogram(asked: Histogram.Asked, limits: Histogram.Limits): Either[Problems, Histogram] =
      histogrammed(
        asked,
        limits,
        site,
        new Read:
          def spans(filter: Filter, scope: Search.Scope): Either[Problems, Vector[Histogram.Span]] =
            Right(treeRows(asked.unit, filter, scope, Tree.Places.Omitted).map(_.span))
          def located(
              unit: Histogram.Unit,
              filter: Filter,
              scope: Search.Scope,
              places: Tree.Places
          ): Either[Problems, Tree.Located] =
            if SourcePlaces.indexes(unit, filter, places) then
              val index = SourcePlaces.Index.of(SourcePlaces.of(placed.get()))
              site.places
                .gazetteer(index.places)
                .map(gazetteer =>
                  SourcePlaces
                    .Indexed(index = index, gazetteer = gazetteer)
                    .located(treeRows(unit, filter, scope, Tree.Places.Omitted))
                )
            else SearchService.located(site.places, places, treeRows(unit, filter, scope, places))
          def undated(unit: Histogram.Unit, filter: Filter, scope: Search.Scope): Either[Problems, Histogram.Count] =
            Right(undatedRows(unit, filter, scope))
      )

    private def undatedRows(unit: Histogram.Unit, open: Filter, scope: Search.Scope): Histogram.Count =
      val library = state.get()
      val links = placed.get().map(link => link.finding.id -> link.places).toMap
      val reach = scope.places.collect { case (word, Search.Reach.Within(_, ids)) => word -> ids.toSet }
      val narrowed = open.sourceOnly
      val sources = library.sources.values.toVector
        .map(source => Search.Row(source, text(library, source, narrowed)))
        .filter(row => selects(narrowed, scope, row, library, Vector.empty))
        .map(_.source)
      def matching(source: Source): Vector[Finding] =
        library.findings
          .filter(_.citekey == source.citekey)
          .filter(finding =>
            spotted(open, reach, Spot(finding = finding, source = source), links.getOrElse(finding.id, Vector.empty))
          )
      Histogram.Count.of(unit match
        case Histogram.Unit.Findings =>
          sources.map(source => matching(source).count(_.period.isEmpty)).sum
        case Histogram.Unit.Sources | Histogram.Unit.Starts =>
          sources.count { source =>
            val matched = matching(source)
            (!open.placeCriteria || matched.nonEmpty) && source.period.isEmpty && matched.forall(_.period.isEmpty)
          })

    private def treeRows(
        unit: Histogram.Unit,
        normal: Filter,
        scope: Search.Scope,
        places: Tree.Places
    ): Vector[Tree.Row] =
      val library = state.get()
      val links = placed.get().map(link => link.finding.id -> link.places).toMap
      val reach = scope.places.collect { case (word, Search.Reach.Within(_, ids)) => word -> ids.toSet }
      val narrowed = normal.sourceOnly
      val placeOnly = normal.spanning(Filter.Bounds.open)
      val sources = library.sources.values.toVector
        .map(source => Search.Row(source, text(library, source, narrowed)))
        .filter(row => selects(narrowed, scope, row, library, Vector.empty))
        .sorted(using order(normal.sort))
        .map(_.source)
      def matching(source: Source, filter: Filter): Vector[Finding] =
        library.findings
          .filter(_.citekey == source.citekey)
          .filter(finding =>
            spotted(
              filter,
              reach,
              Spot(finding = finding, source = source),
              links.getOrElse(finding.id, Vector.empty)
            )
          )
      unit match
        case Histogram.Unit.Findings =>
          sources.flatMap(source =>
            matching(source, normal)
              .sortBy(_.id)
              .map(finding =>
                Tree.Row(
                  key = Tree.Key.OfFinding(finding.id),
                  citekey = source.citekey,
                  title = source.title,
                  span = Histogram.Span(start = finding.period.map(_.start), end = finding.period.map(_.end)),
                  places = places.kept(links.getOrElse(finding.id, Vector.empty).distinct.sorted)
                )
              )
          )
        case Histogram.Unit.Sources | Histogram.Unit.Starts =>
          sources.flatMap { source =>
            val matched = matching(source, placeOnly)
            val periods = matched.flatMap(_.period)
            val inWindow = source.period.exists(normal.span.meets) || periods.exists(normal.span.meets)
            Option.when((!normal.placeCriteria || matched.nonEmpty) && inWindow)(
              Tree.Row(
                key = Tree.Key.OfSource(source.citekey),
                citekey = source.citekey,
                title = source.title,
                span = Histogram.Span(
                  start = source.period.map(_.start).orElse(periods.map(_.start).minOption),
                  end = source.period.map(_.end).orElse(periods.map(_.end).maxOption)
                ),
                places =
                  places.kept(matched.flatMap(finding => links.getOrElse(finding.id, Vector.empty)).distinct.sorted)
              )
            )
          }

    private def valuesOf(
        field: Facet.Field,
        source: Source,
        findings: Vector[Finding],
        linked: Vector[SourcePlaces.Link],
        labelOf: Map[Place.Id, Place.Label]
    ): Vector[Facet.Value] = field match
      case Facet.Field.Tags =>
        source.tags.map(Facet.Value.lift.carried(_)) ++ findings.flatMap(_.tags).map(Facet.Value.lift.carried(_))
      case Facet.Field.Authors => source.authors.map(Facet.Value.lift.carried(_))
      case Facet.Field.Places  =>
        source.regions.map(Facet.Value.lift.carried(_)) ++
          findings.flatMap(_.region).map(Facet.Value.lift.carried(_)) ++
          linked
            .filter(_.citekey == source.citekey)
            .flatMap(link => labelOf.get(link.place))
            .map(Facet.Value.lift.carried(_))
      case Facet.Field.Topics     => source.topics.map(Facet.Value.lift.carried(_))
      case Facet.Field.Status     => Vector(Facet.Value.of(source.status))
      case Facet.Field.Provenance =>
        Vector(source.provenance.fold(Facet.Value.unknownProvenance)(Facet.Value.lift.carried(_)))

    private def spotted(
        filter: Filter,
        reach: Map[Filter.PlaceWord, Set[Place.Id]],
        spot: Spot,
        at: Vector[Place.Id]
    ): Boolean =
      val finding = spot.finding
      (!filter.span.bounded || finding.period.exists(filter.span.meets)) &&
      filter.box.forall(box => finding.point.exists(box.holds)) &&
      filter.tags.forall(tag => finding.tags.exists(same(_, tag)) || spot.source.tags.exists(same(_, tag))) &&
      (filter.places.isEmpty || filter.places.exists(word =>
        reach.get(word) match
          case Some(ids) => at.exists(ids.contains)
          case None      => contains(finding.region.toVector, word)
      ))

    private def spotOrder: Ordering[Spot] =
      Ordering
        .by[Spot, Option[Year]](_.finding.period.map(_.start))(using last(Ordering[Year]))
        .orElse(Ordering.by[Spot, Citekey](_.finding.citekey))
        .orElse(Ordering.by[Spot, Finding.Id](_.finding.id))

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
      filter.box.forall(box => findings.exists(_.point.exists(box.holds))) &&
      scope.linked.admits(source.citekey)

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
