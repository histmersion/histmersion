package com.histmersion
package domain.library.search

import domain.catalogue.places.{CatalogueState, Place, PlaceScopeService}
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.geo.{Latitude, LatLon, Longitude}
import domain.kernel.paging.Paging
import domain.kernel.time.{Period, Year}
import domain.library.{Citekey, LibraryState}
import domain.library.findings.Finding
import domain.library.sources.{Samples, Source}
import util.database.SharedState
import util.identity.Record

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.Instant

abstract class SearchServiceContract extends FunSuite:
  protected def withService[A](seeded: LibraryState, placed: Vector[Search.Placed])(use: SearchService => A): A

  protected def site: SearchService.Site =
    SearchService.Site(
      places = PlaceScopeService.InMemory(SharedState(SearchServiceContract.catalogue)),
      snippet = Search.SnippetWords(30),
      goals = goal => Right(SearchServiceContract.linked.getOrElse(goal, Vector.empty))
    )

  private def tell = Samples.tell.citekey
  private def cove = Samples.cove.citekey
  private def bare = Samples.bare.citekey

  private def walls: Finding = Finding(
    id = Finding.Id("zqalpha1990_tell#0"),
    uid = Id.v7[Record](Instant.parse("2026-12-05T09:10:00Z"), Id.Random(high = 21L, low = 22L)),
    citekey = tell,
    claim = Finding.Claim("The walls of Zqtell were raised."),
    region = Some(Finding.Region("Zqtell")),
    point = Some(LatLon(Latitude(40.0), Longitude(34.6))),
    period = Period.from(start = Year(-1520L), end = Year(-1480L)).toOption,
    periodName = None,
    tags = Vector(Finding.Tag("zq-claim")),
    confidence = None,
    significance = None,
    creator = Creator.Unknown(job = None),
    created = None,
    updated = Finding.Time.lift.carried(Samples.Moment.at("2026-12-03T10:00:00Z")),
    origin = Samples.origin
  )

  private def harbour: Finding = Finding(
    id = Finding.Id("zqbeta2001_cove#0"),
    uid = Id.v7[Record](Instant.parse("2026-12-05T09:12:00Z"), Id.Random(high = 23L, low = 24L)),
    citekey = cove,
    claim = Finding.Claim("A harbour across the date line."),
    region = Some(Finding.Region("Zqcove")),
    point = Some(LatLon(Latitude(-12.5), Longitude(-170.25))),
    period = Period.from(start = Year(-1300L), end = Year(-1250L)).toOption,
    periodName = None,
    tags = Vector(Finding.Tag("ZQ-Port")),
    confidence = None,
    significance = None,
    creator = Creator.Unknown(job = None),
    created = None,
    updated = Finding.Time.lift.carried(Samples.Moment.at("2026-12-03T11:00:00Z")),
    origin = Samples.origin
  )

  protected def library: LibraryState = LibraryState(
    sources = Map(tell -> Samples.tell, cove -> Samples.cove, bare -> Samples.bare),
    renamed = Map.empty,
    bodies = Map(tell -> Samples.tellBody),
    scans = Map.empty,
    edges = Vector.empty,
    unresolved = Vector.empty,
    findings = Vector(walls, harbour)
  )

  protected def placed: Vector[Search.Placed] =
    Vector(
      Search.Placed(finding = walls, places = Vector(SearchServiceContract.zqtell)),
      Search.Placed(finding = harbour, places = Vector.empty)
    )

  private def page: Paging = Paging.first(Paging.Size(20))

  private def asked(
      words: Option[Filter.Words] = None,
      title: Option[Filter.TitlePart] = None,
      tags: Vector[Filter.Tag] = Vector.empty,
      authors: Vector[Filter.AuthorPart] = Vector.empty,
      places: Vector[Filter.PlaceWord] = Vector.empty,
      statuses: Vector[Source.Status] = Vector.empty,
      years: Filter.Bounds = Filter.Bounds.open,
      span: Filter.Bounds = Filter.Bounds.open,
      box: Option[Filter.Box] = None,
      sort: Filter.Sort = Filter.Sort.Relevance,
      goal: Option[Filter.Goal] = None
  ): Filter =
    Filter(
      words = words,
      title = title,
      tags = tags,
      authors = authors,
      places = places,
      topics = Vector.empty,
      statuses = statuses,
      years = years,
      span = span,
      box = box,
      goal = goal,
      sort = sort
    )

  private def listed(found: Either[?, Search.Found]): Either[?, Vector[(Citekey, Vector[Search.Why])]] =
    found.map(_.hits.map(hit => hit.source.citekey -> hit.why))

  test("everything is listed by citations, most first, those without last, then by citekey; a page and its total"):
    withService(library, placed) { search =>
      assertEquals(
        search.sources(Filter.everything, page).map(found => (found.hits.map(_.source.citekey), found.total)),
        Right((Vector(tell, cove, bare), Paging.Total(3)))
      )
      assertEquals(
        search
          .sources(Filter.everything, Paging(size = Paging.Size(1), from = Paging.Offset(1)))
          .map(found => (found.hits.map(_.source.citekey), found.total, found.from)),
        Right((Vector(cove), Paging.Total(3), Paging.Offset(1)))
      )
    }

  test("a tag on the source or on one of its findings selects it, ignoring case, and says why"):
    withService(library, placed) { search =>
      val found = search.sources(asked(tags = Vector(Filter.Tag("ZQ-TRADE"))), page)
      assertEquals(listed(found), Right(Vector(tell -> Vector(Search.Why.Tagged(Filter.Tag("ZQ-TRADE"))))))
      val port = search.sources(asked(tags = Vector(Filter.Tag("zq-port"))), page)
      assertEquals(listed(port), Right(Vector(cove -> Vector.empty)))
      assertEquals(
        port.map(_.hits.flatMap(_.matched.map(matched => (matched.finding.id, matched.why)))),
        Right(Vector(harbour.id -> Vector(Search.Match.Why.Tagged(Filter.Tag("zq-port")))))
      )
    }

  test("any author part, a status, the publication years and the title part narrow the list"):
    withService(library, placed) { search =>
      assertEquals(
        listed(search.sources(asked(authors = Vector(Filter.AuthorPart("zqwriter"))), page)),
        Right(
          Vector(
            tell -> Vector(Search.Why.Authored(Source.Author("Zqwriter, Bo"))),
            cove -> Vector(Search.Why.Authored(Source.Author("Zqwriter, Bo")))
          )
        )
      )
      assertEquals(
        listed(search.sources(asked(statuses = Vector(Source.Status.Unassessed)), page)),
        Right(Vector(bare -> Vector(Search.Why.HasStatus(Source.Status.Unassessed))))
      )
      assertEquals(
        listed(
          search.sources(asked(years = Filter.Bounds(lower = Some(Year(2005L)), upper = Some(Year(1995L)))), page)
        ),
        Right(Vector(cove -> Vector(Search.Why.Published(Year(2001L)))))
      )
      assertEquals(
        listed(search.sources(asked(title = Some(Filter.TitlePart("HARBOUR at"))), page)),
        Right(Vector(cove -> Vector.empty))
      )
    }

  test("the sorts order the list, ties and gaps by citekey"):
    withService(library, placed) { search =>
      def sorted(sort: Filter.Sort) = search.sources(asked(sort = sort), page).map(_.hits.map(_.source.citekey))
      assertEquals(sorted(Filter.Sort.Newest), Right(Vector(cove, tell, bare)))
      assertEquals(sorted(Filter.Sort.Oldest), Right(Vector(tell, cove, bare)))
      assertEquals(sorted(Filter.Sort.Title), Right(Vector(cove, tell, bare)))
      assertEquals(sorted(Filter.Sort.PeriodStart), Right(Vector(tell, cove, bare)))
    }

  test("a selection counts every selected source exactly and reads at most the first few in citekey order"):
    withService(library, placed) { search =>
      def selected(filter: Filter, most: Search.Selection.Most) =
        search.selection(filter, most).map(found => (found.total, found.sources.map(_.citekey)))
      val five = Search.Selection.Most(5)
      assertEquals(selected(Filter.everything, Search.Selection.Most(2)), Right((Paging.Total(3), Vector(tell, cove))))
      assertEquals(selected(Filter.everything, five), Right((Paging.Total(3), Vector(tell, cove, bare))))
      assertEquals(selected(Filter.everything, Search.Selection.Most(0)), Right((Paging.Total(3), Vector.empty)))
      assertEquals(
        selected(
          asked(authors = Vector(Filter.AuthorPart("zqwriter")), sort = Filter.Sort.Newest),
          Search.Selection.Most(1)
        ),
        Right((Paging.Total(2), Vector(tell)))
      )
      assertEquals(
        selected(asked(places = Vector(Filter.PlaceWord("zq_land"))), five),
        Right((Paging.Total(1), Vector(tell)))
      )
      assertEquals(
        selected(asked(title = Some(Filter.TitlePart("absent"))), five),
        Right((Paging.Total(0), Vector.empty))
      )
    }

  private def punctuated: Vector[Source] =
    Vector(
      Citekey("zqb2000_x"),
      Citekey("zq_a2000_x"),
      Citekey("zq.a2000_x"),
      Citekey("zqa2000_x"),
      Citekey("zq-b2000_x"),
      Citekey("zq0a2000_x")
    ).zipWithIndex.map { (citekey, index) =>
      Samples.bare
        .modify(_.citekey)
        .setTo(citekey)
        .modify(_.uid)
        .setTo(Id.v7[Record](Instant.parse("2026-12-05T09:30:00Z"), Id.Random(high = 31L, low = 40L + index)))
        .modify(_.calibre)
        .setTo(None)
    }

  test("a capped selection reads its sources in the twin's citekey order, wherever a collation would differ"):
    val seeded = LibraryState.empty.modify(_.sources).setTo(punctuated.map(source => source.citekey -> source).toMap)
    withService(seeded, Vector.empty) { search =>
      assertEquals(
        search.selection(Filter.everything, Search.Selection.Most(4)).map(_.sources.map(_.citekey)),
        Right(punctuated.map(_.citekey).sorted.take(4))
      )
      assertEquals(
        search.selection(Filter.everything, Search.Selection.Most(10)).map(_.sources.map(_.citekey)),
        Right(
          Vector(
            Citekey("zq-b2000_x"),
            Citekey("zq.a2000_x"),
            Citekey("zq0a2000_x"),
            Citekey("zq_a2000_x"),
            Citekey("zqa2000_x"),
            Citekey("zqb2000_x")
          )
        )
      )
    }

  test("membership names which of the asked citekeys a filter selects, with the filter's exact total"):
    withService(library, placed) { search =>
      val writers = asked(authors = Vector(Filter.AuthorPart("zqwriter")))
      assertEquals(
        search.membership(writers, Set(tell, bare, Citekey("zqmissing2000_x"))),
        Right(Search.Membership(total = Paging.Total(2), members = Set(tell)))
      )
      assertEquals(search.membership(writers, Set.empty), Right(Search.Membership(Paging.Total(2), Set.empty)))
      assertEquals(
        search.membership(asked(tags = Vector(Filter.Tag("ZQ-PORT"))), Set(tell, cove)),
        Right(Search.Membership(Paging.Total(1), Set(cove)))
      )
    }

  test("a place id reaches the findings placed within it; a word that is no place matches regions by name"):
    withService(library, placed) { search =>
      val land = search.sources(asked(places = Vector(Filter.PlaceWord("zq_land"))), page)
      assertEquals(listed(land), Right(Vector(tell -> Vector.empty)))
      assertEquals(
        land.map(_.hits.flatMap(_.matched.map(matched => (matched.places, matched.why)))),
        Right(Vector(Vector(Place.Label("Zqtell")) -> Vector(Search.Match.Why.AtPlace(Place.Label("Zqland")))))
      )
      assertEquals(
        listed(search.sources(asked(places = Vector(Filter.PlaceWord("anatol"))), page)),
        Right(Vector(tell -> Vector(Search.Why.InRegion(Source.Region("Anatolia")))))
      )
      assertEquals(
        search
          .sources(asked(places = Vector(Filter.PlaceWord("zqcove"))), page)
          .map(_.hits.map(hit => hit.source.citekey -> hit.matched.flatMap(_.why))),
        Right(Vector(cove -> Vector(Search.Match.Why.AtPlace(Place.Label("zqcove")))))
      )
    }

  test("spots: the findings a filter selects, earliest first, a page and its total"):
    withService(library, placed) { search =>
      def spotted(filter: Filter, paging: Paging = page) =
        search.spots(filter, paging).map(found => (found.items.map(_.finding.id), found.total))
      assertEquals(spotted(Filter.everything), Right((Vector(walls.id, harbour.id), Paging.Total(2))))
      assertEquals(
        spotted(Filter.everything, Paging(size = Paging.Size(1), from = Paging.Offset(1))),
        Right((Vector(harbour.id), Paging.Total(2)))
      )
      assertEquals(
        spotted(asked(span = Filter.Bounds(lower = Some(Year(-1290L)), upper = Some(Year(-1250L))))),
        Right((Vector(harbour.id), Paging.Total(1)))
      )
      assertEquals(
        spotted(asked(places = Vector(Filter.PlaceWord("zq_land")))),
        Right((Vector(walls.id), Paging.Total(1)))
      )
      assertEquals(
        spotted(asked(places = Vector(Filter.PlaceWord("zqcove")))),
        Right((Vector(harbour.id), Paging.Total(1)))
      )
      assertEquals(
        spotted(asked(tags = Vector(Filter.Tag("ZQ-TRADE")))),
        Right((Vector(walls.id), Paging.Total(1)))
      )
      assertEquals(
        spotted(asked(authors = Vector(Filter.AuthorPart("nobody")))),
        Right((Vector.empty, Paging.Total(0)))
      )
      assertEquals(
        search.spots(Filter.everything, page).map(_.items.map(_.source.citekey)),
        Right(Vector(tell, cove))
      )
    }

  test("a matched finding names every place it is placed at once, in label order"):
    val twice = Vector(
      Search.Placed(finding = walls, places = Vector(SearchServiceContract.zqtell, SearchServiceContract.zqland)),
      Search.Placed(finding = harbour, places = Vector.empty)
    )
    withService(library, twice) { search =>
      assertEquals(
        search
          .sources(asked(places = Vector(Filter.PlaceWord("zq_tell"))), page)
          .map(_.hits.flatMap(_.matched.map(matched => (matched.finding.id, matched.places)))),
        Right(Vector(walls.id -> Vector(Place.Label("Zqland"), Place.Label("Zqtell"))))
      )
    }

  test("a span meets a source's period or a finding's; a box holds a finding's point, across the date line"):
    withService(library, placed) { search =>
      val span = search.sources(
        asked(span = Filter.Bounds(lower = Some(Year(-1290L)), upper = Some(Year(-1500L)))),
        page
      )
      assertEquals(
        span.map(_.hits.map(hit => hit.source.citekey -> hit.matched.map(_.why))),
        Right(
          Vector(
            tell -> Vector(Vector(Search.Match.Why.InPeriod)),
            cove -> Vector(Vector(Search.Match.Why.InPeriod))
          )
        )
      )
      assertEquals(
        span.map(_.hits.headOption.map(_.why)),
        Right(Some(Vector(Search.Why.InPeriod(Samples.lateBronze.getOrElse(fail("no late bronze age"))))))
      )
      val across = Filter.Box(
        west = Longitude(170.0),
        south = Latitude(-25.0),
        east = Longitude(-170.0),
        north = Latitude(-10.0)
      )
      assertEquals(
        search
          .sources(asked(box = Some(across)), page)
          .map(_.hits.map(hit => hit.source.citekey -> hit.matched.map(_.why))),
        Right(Vector(cove -> Vector(Vector(Search.Match.Why.InBox))))
      )
    }

  test("words in the title or the summary, or in one part of the body, say where they matched"):
    withService(library, placed) { search =>
      assertEquals(
        listed(search.sources(asked(words = Some(Filter.Words("harbour")), sort = Filter.Sort.Cited), page)),
        Right(
          Vector(
            tell -> Vector(
              Search.Why.SummaryMatches(Filter.Words("harbour")),
              Search.Why.TextMatches(Filter.Words("harbour"))
            ),
            cove -> Vector(Search.Why.TitleMatches(Filter.Words("harbour")))
          )
        )
      )
      assertEquals(
        listed(search.sources(asked(words = Some(Filter.Words("tin")), sort = Filter.Sort.Cited), page)),
        Right(Vector(tell -> Vector(Search.Why.TextMatches(Filter.Words("tin")))))
      )
    }

  test("a goal keeps only the sources linked to it, in the list, the spots and the facets; an unknown goal keeps none"):
    withService(library, placed) { search =>
      val watched = asked(goal = Some(SearchServiceContract.watched))
      assertEquals(search.sources(watched, page).map(_.hits.map(_.source.citekey)), Right(Vector(cove)))
      assertEquals(
        search.sources(asked(goal = Some(Filter.Goal("zq-nobody"))), page).map(_.hits.map(_.source.citekey)),
        Right(Vector.empty)
      )
      assertEquals(
        search.spots(watched, page).map(found => (found.items.map(_.finding.id), found.total)),
        Right((Vector(harbour.id), Paging.Total(1)))
      )
      assertEquals(facets(search, Facet.Field.Status, filter = watched), Right(counted(Facet.Value("current") -> one)))
      assertEquals(
        search
          .sources(asked(goal = Some(SearchServiceContract.watched), tags = Vector(Filter.Tag("zq-claim"))), page)
          .map(_.hits.map(_.source.citekey)),
        Right(Vector.empty)
      )
      assertEquals(
        search.membership(watched, Set(tell, cove, bare)).map(found => (found.total, found.members)),
        Right((Paging.Total(1), Set(cove)))
      )
    }

  private def facets(
      search: SearchService,
      field: Facet.Field,
      prefix: Option[Facet.Prefix] = None,
      filter: Filter = Filter.everything,
      size: Paging.Size = Paging.Size(20)
  ): Either[?, Vector[(Facet.Value, Facet.Count, Option[Place.Called])]] =
    search
      .facets(Facet.Asked(field = field, prefix = prefix, filter = filter, size = size))
      .map(_.map(facet => (facet.value, facet.count, facet.place)))

  private def counted(pairs: (Facet.Value, Facet.Count)*): Vector[(Facet.Value, Facet.Count, Option[Place.Called])] =
    pairs.toVector.map((value, count) => (value, count, None))

  private def one: Facet.Count = Facet.Count(1)

  test("a facet counts the sources each value of a field leaves, most first, then by the value ignoring case"):
    withService(library, placed) { search =>
      assertEquals(
        facets(search, Facet.Field.Tags),
        Right(
          counted(
            Facet.Value("zq-claim") -> one,
            Facet.Value("zq-oracle") -> one,
            Facet.Value("ZQ-Port") -> one,
            Facet.Value("zq-trade") -> one
          )
        )
      )
      assertEquals(
        facets(search, Facet.Field.Authors),
        Right(counted(Facet.Value("Zqwriter, Bo") -> Facet.Count(2), Facet.Value("Zqauthor, Ann") -> one))
      )
      assertEquals(
        facets(search, Facet.Field.Status),
        Right(counted(Facet.Value("contested") -> one, Facet.Value("current") -> one, Facet.Value("unassessed") -> one))
      )
      assertEquals(
        facets(search, Facet.Field.Provenance),
        Right(counted(Facet.Value("unknown") -> Facet.Count(2), Facet.Value("openalex") -> one))
      )
      assertEquals(facets(search, Facet.Field.Topics), Right(counted(Facet.Value("bronze age") -> one)))
      assertEquals(
        facets(search, Facet.Field.Tags, size = Paging.Size(1)),
        Right(counted(Facet.Value("zq-claim") -> one))
      )
    }

  test("a facet is narrowed by the filter and by a prefix that ignores case and reads an underscore as a space"):
    withService(library, placed) { search =>
      assertEquals(
        facets(search, Facet.Field.Status, filter = asked(statuses = Vector(Source.Status.Contested))),
        Right(counted(Facet.Value("contested") -> one))
      )
      assertEquals(
        facets(search, Facet.Field.Tags, prefix = Some(Facet.Prefix(" ZQ-P"))),
        Right(counted(Facet.Value("ZQ-Port") -> one))
      )
      assertEquals(
        facets(search, Facet.Field.Authors, prefix = Some(Facet.Prefix("zqwriter,_b"))),
        Right(counted(Facet.Value("Zqwriter, Bo") -> Facet.Count(2)))
      )
    }

  test("the places facet joins regions, the findings' regions and their places' labels, and calls each by name"):
    withService(library, placed) { search =>
      assertEquals(
        facets(search, Facet.Field.Places),
        Right(
          Vector(
            (Facet.Value("Anatolia"), Facet.Count(1), None),
            (Facet.Value("Zqcove"), Facet.Count(1), None),
            (
              Facet.Value("Zqtell"),
              Facet.Count(1),
              Some(Place.Called(id = SearchServiceContract.zqtell, standing = Place.Standing.Contested))
            )
          )
        )
      )
      assertEquals(
        facets(search, Facet.Field.Places, prefix = Some(Facet.Prefix("zqt"))).map(_.map((value, _, _) => value)),
        Right(Vector(Facet.Value("Zqtell")))
      )
    }

  test("two places of one label count each source once under that label, whichever of its findings they hold"):
    val both = Vector(
      Search.Placed(finding = walls, places = Vector(SearchServiceContract.zqtell, SearchServiceContract.zqtellToo)),
      Search.Placed(finding = harbour, places = Vector(SearchServiceContract.zqtellToo))
    )
    withService(library, both) { search =>
      assertEquals(
        facets(search, Facet.Field.Places).map(_.map((value, count, _) => value -> count)),
        Right(
          Vector(
            Facet.Value("Zqtell") -> Facet.Count(2),
            Facet.Value("Anatolia") -> Facet.Count(1),
            Facet.Value("Zqcove") -> Facet.Count(1)
          )
        )
      )
    }

  private def timeline(most: Int): Histogram.Limits =
    Histogram.Limits(
      window = Histogram.Window(earliest = Year(-12000L), latest = Year(2026L), from = Year(-3500L), to = Year(-500L)),
      most = Histogram.Count.of(most),
      depth = Histogram.Depth(2),
      samples = Histogram.Samples(3)
    )

  private def grown(
      search: SearchService,
      grouping: Histogram.Grouping,
      unit: Histogram.Unit = Histogram.Unit.Sources,
      filter: Filter = Filter.everything,
      depth: Option[Histogram.Depth] = None
  ): Either[?, Histogram] =
    search.histogram(
      Histogram.Asked(
        unit = unit,
        grouping = grouping,
        filter = filter.spanning(Filter.Bounds(lower = Some(Year(-1600L)), upper = Some(Year(-1201L)))),
        width = None,
        depth = depth,
        samples = None,
        asOf = None
      ),
      timeline(2000)
    )

  private def region(id: Place.Id, label: Place.Label, standing: Place.Standing): Tree.Heading =
    Tree.Heading.Region(
      Place.Node(
        id = id,
        label = label,
        kind = Place.Kind.region,
        bounds = Place.Bounds.open,
        standing = standing,
        withdrawal = Place.Withdrawal.Current
      )
    )

  private def leaf(heading: Tree.Heading, samples: Vector[Source]): Tree.Bucket =
    Tree.Bucket(
      heading = heading,
      count = Histogram.Count.of(1),
      overlap = Histogram.Count.of(0),
      alsoUnder = Vector.empty,
      children = Vector.empty,
      samples = samples.map(source => Tree.Sample(citekey = source.citekey, title = source.title))
    )

  private def zqland: Tree.Bucket =
    Tree.Bucket(
      heading = region(SearchServiceContract.zqland, Place.Label("Zqland"), Place.Standing.Settled),
      count = Histogram.Count.of(1),
      overlap = Histogram.Count.of(0),
      alsoUnder = Vector.empty,
      children = Vector(
        leaf(
          region(SearchServiceContract.zqtell, Place.Label("Zqtell"), Place.Standing.Contested),
          Vector(Samples.tell)
        )
      ),
      samples = Vector.empty
    )

  test("by region, a source hangs under the places of its matching findings, read at the window's middle"):
    withService(library, placed) { search =>
      val unlocated = leaf(Tree.Heading.Unlocated, Vector(Samples.cove))
      assertEquals(
        grown(search, Histogram.Grouping.Region).map(found => (found.bins, found.tree)),
        Right(
          (
            Vector.empty,
            Tree(
              buckets = Vector(zqland, unlocated),
              total = Histogram.Count.of(2),
              asOf = Some(Histogram.Edge(-1401L))
            )
          )
        )
      )
      assertEquals(
        grown(search, Histogram.Grouping.Region, unit = Histogram.Unit.Findings).map(_.tree.buckets),
        Right(Vector(zqland, unlocated))
      )
    }

  test("one gazetteer place asked roots the tree there; time alone draws no tree unless a depth is asked"):
    withService(library, placed) { search =>
      assertEquals(
        grown(search, Histogram.Grouping.Region, filter = asked(places = Vector(Filter.PlaceWord("zq_land"))))
          .map(_.tree.buckets),
        Right(Vector(zqland))
      )
      assertEquals(grown(search, Histogram.Grouping.Time).map(_.tree), Right(Tree.empty))
      val timed = grown(search, Histogram.Grouping.Time, depth = Some(Histogram.Depth(1)))
      assertEquals(timed.map(found => (found.tree.total, found.tree.asOf)), Right((Histogram.Count.of(2), None)))
      assertEquals(
        timed.map(_.tree.buckets.map(_.heading).headOption),
        Right(Some(Tree.Heading.Years(start = Histogram.Edge(-1450L), end = Histogram.Edge(-1441L))))
      )
      assertEquals(
        grown(search, Histogram.Grouping.TimeRegion).map(found => (found.bins.size, found.tree.asOf)),
        Right((40, None))
      )
    }

  private def bars(
      search: SearchService,
      unit: Histogram.Unit,
      filter: Filter = Filter.everything,
      most: Int = 2000
  ): Either[?, Vector[(Histogram.Edge, Histogram.Count)]] =
    search
      .histogram(
        Histogram.Asked(
          unit = unit,
          grouping = Histogram.Grouping.Time,
          filter = filter.spanning(Filter.Bounds(lower = Some(Year(-1600L)), upper = Some(Year(-1201L)))),
          width = Some(Histogram.Width(100L)),
          depth = None,
          samples = None,
          asOf = None
        ),
        timeline(most)
      )
      .map(_.bins.map(bin => bin.start -> bin.count))

  private def counts(numbers: Int*): Vector[(Histogram.Edge, Histogram.Count)] =
    Vector(Histogram.Edge(-1600L), Histogram.Edge(-1500L), Histogram.Edge(-1400L), Histogram.Edge(-1300L))
      .zip(numbers.map(Histogram.Count.of))

  test("a histogram counts the sources whose period, or a matching finding's, overlaps each bucket"):
    withService(library, placed) { search =>
      assertEquals(bars(search, Histogram.Unit.Sources), Right(counts(0, 1, 1, 2)))
      assertEquals(bars(search, Histogram.Unit.Findings), Right(counts(1, 1, 0, 1)))
      assertEquals(bars(search, Histogram.Unit.Starts), Right(counts(0, 1, 0, 1)))
      assertEquals(
        bars(search, Histogram.Unit.Sources, filter = asked(tags = Vector(Filter.Tag("zq-claim")))),
        Right(counts(0, 1, 1, 1))
      )
    }

  test("a histogram counts what has no date apart, under the same filter, whatever its window and grouping"):
    val undatedNote = harbour
      .modify(_.id)
      .setTo(Finding.Id("zqnone2000_x#0"))
      .modify(_.uid)
      .setTo(Id.v7[Record](Instant.parse("2026-12-05T09:14:00Z"), Id.Random(high = 25L, low = 26L)))
      .modify(_.citekey)
      .setTo(bare)
      .modify(_.claim)
      .setTo(Finding.Claim("Undated, unplaced."))
      .modify(_.region)
      .setTo(None)
      .modify(_.point)
      .setTo(None)
      .modify(_.period)
      .setTo(None)
      .modify(_.tags)
      .setTo(Vector.empty)
    val seeded = library.modify(_.findings).setTo(library.findings :+ undatedNote)
    def undated(unit: Histogram.Unit, grouping: Histogram.Grouping, filter: Filter): Either[?, Histogram.Count] =
      withService(seeded, placed)(search => grown(search, grouping, unit, filter).map(_.undated))
    Vector(Histogram.Grouping.Time, Histogram.Grouping.Region).foreach { grouping =>
      assertEquals(undated(Histogram.Unit.Sources, grouping, Filter.everything), Right(Histogram.Count.of(1)))
      assertEquals(undated(Histogram.Unit.Starts, grouping, Filter.everything), Right(Histogram.Count.of(1)))
      assertEquals(undated(Histogram.Unit.Findings, grouping, Filter.everything), Right(Histogram.Count.of(1)))
    }
    val tagged = asked(tags = Vector(Filter.Tag("zq-claim")))
    assertEquals(undated(Histogram.Unit.Sources, Histogram.Grouping.Time, tagged), Right(Histogram.Count.of(0)))
    assertEquals(undated(Histogram.Unit.Findings, Histogram.Grouping.Time, tagged), Right(Histogram.Count.of(0)))
    withService(library, placed) { search =>
      assertEquals(
        grown(search, Histogram.Grouping.Time, Histogram.Unit.Findings).map(_.undated),
        Right(Histogram.Count.of(0))
      )
      assertEquals(
        grown(search, Histogram.Grouping.Time, Histogram.Unit.Sources).map(_.undated),
        Right(Histogram.Count.of(1))
      )
    }

  test("a window needing more buckets than the setting allows is refused"):
    withService(library, placed) { search =>
      assert(bars(search, Histogram.Unit.Sources, most = 3).isLeft)
    }

  test("SQL and memory histogram twins skip year zero for sources, finding fallback, starts and time trees"):
    val spanning = Period.from(start = Year(-2L), end = Year(2L)).toOption
    val crossing = Period.from(start = Year(-1L), end = Year(1L)).toOption
    val before = walls.modify(_.period).setTo(Period.from(start = Year(-2L), end = Year(-1L)).toOption)
    val after = harbour.modify(_.period).setTo(Period.from(start = Year(1L), end = Year(2L)).toOption)
    val seeded = library
      .modify(_.sources)
      .setTo(
        Map(
          tell -> Samples.tell.modify(_.period).setTo(spanning),
          cove -> Samples.cove.modify(_.period).setTo(None),
          bare -> Samples.bare.modify(_.period).setTo(crossing)
        )
      )
      .modify(_.findings)
      .setTo(Vector(before, after))
    withService(seeded, Vector(Search.Placed(before, Vector.empty), Search.Placed(after, Vector.empty))) { search =>
      val filter = Filter.everything.spanning(Filter.Bounds(lower = Some(Year(-2L)), upper = Some(Year(2L))))
      val asked = Histogram.Asked(
        unit = Histogram.Unit.Sources,
        grouping = Histogram.Grouping.Time,
        filter = filter,
        width = Some(Histogram.Width(1L)),
        depth = None,
        samples = None,
        asOf = None
      )
      val bounded = timeline(4)
      val edges = Vector(Histogram.Edge(-2L), Histogram.Edge(-1L), Histogram.Edge(1L), Histogram.Edge(2L))
      def counted(unit: Histogram.Unit, expected: Vector[Histogram.Count]): Unit =
        val result = search.histogram(asked.modify(_.unit).setTo(unit), bounded)
        assertEquals(result.map(_.bins.map(bin => (bin.start, bin.end))), Right(edges.map(edge => (edge, edge))))
        assertEquals(result.map(_.bins.map(_.count)), Right(expected))
      counted(
        Histogram.Unit.Sources,
        Vector(Histogram.Count(1), Histogram.Count(2), Histogram.Count(3), Histogram.Count(2))
      )
      counted(
        Histogram.Unit.Findings,
        Vector(Histogram.Count(1), Histogram.Count(1), Histogram.Count(1), Histogram.Count(1))
      )
      counted(
        Histogram.Unit.Starts,
        Vector(Histogram.Count(1), Histogram.Count(1), Histogram.Count(1), Histogram.Count(0))
      )
      def historical(buckets: Vector[Tree.Bucket]): Boolean = buckets.forall { bucket =>
        val valid = bucket.heading match
          case Tree.Heading.Years(start, end) => start != Histogram.Edge(0L) && end != Histogram.Edge(0L)
          case Tree.Heading.Region(_) | Tree.Heading.Unlocated => true
        valid && historical(bucket.children)
      }
      Histogram.Grouping.values.foreach { grouping =>
        val result = search
          .histogram(
            asked.modify(_.grouping).setTo(grouping).modify(_.width).setTo(Some(Histogram.Width(10L))),
            timeline(2000)
          )
          .getOrElse(fail("the historical histogram must fit"))
        assert(result.bins.forall(bin => bin.start != Histogram.Edge(0L) && bin.end != Histogram.Edge(0L)))
        assert(historical(result.tree.buckets))
      }
    }

object SearchServiceContract:
  def watched: Filter.Goal = Filter.Goal("zq-watch")

  def linked: Map[Filter.Goal, Vector[Citekey]] =
    Map(watched -> Vector(Samples.cove.citekey, Citekey("zqghost2020_absent")))

  def zqland: Place.Id = Place.Id("zq_land")
  def zqtell: Place.Id = Place.Id("zq_tell")
  def zqtellToo: Place.Id = Place.Id("zq_tell_upper")

  def catalogue: CatalogueState = CatalogueState(
    places = Map(
      zqland -> Place(id = zqland, label = Place.Label("Zqland"), provenance = Place.Provenance.Curated),
      zqtellToo -> Place(id = zqtellToo, label = Place.Label("Zqtell"), provenance = Place.Provenance.Curated),
      zqtell -> Place(
        id = zqtell,
        label = Place.Label("Zqtell"),
        provenance = Place.Provenance.Curated,
        properties = Some(Place.Properties("""{"contested":true}"""))
      )
    ),
    renamed = Map.empty,
    scopeRelations =
      Vector(Place.ScopeRelation(child = zqtell, parent = zqland, span = Place.Span(start = None, end = None))),
    names = Vector(named(zqland, Place.Name.Value("Zqland")), named(zqtell, Place.Name.Value("Zqtell")))
  )

  private def named(place: Place.Id, name: Place.Name.Value): Place.Name = Place.Name(
    placeId = place,
    name = name,
    lang = Some(Place.Name.Lang("en")),
    period = Place.Period(start = None, end = None),
    manual = Place.Name.Manual(literal = false),
    importSource = Place.Name.ImportSource(""),
    importRef = Place.Name.ImportRef(""),
    importVersion = None,
    citation = None
  )
