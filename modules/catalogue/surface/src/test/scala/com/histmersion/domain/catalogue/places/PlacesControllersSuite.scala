package com.histmersion
package domain.catalogue.places

import api.catalogue.places.{Place as WirePlace, PlacesOperations}
import api.kernel.time.Year as WireYear
import domain.catalogue.events.{Event, EventService}
import domain.catalogue.gazetteer.GazetteerService
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.principal.{Principal, User}
import domain.kernel.problem.{Outcome, Problems}
import domain.kernel.time.Year
import kernel.boundary.text.Show.shown
import operations.grant.{Authorizer, Grant}
import util.database.SharedState

import munit.FunSuite

import java.time.Instant

final class PlacesControllersSuite extends FunSuite:
  private given Creator = Creator.Unattributed(Creator.Surface.Rest)
  private def refinementRequest: WirePlace.RefineBody = WirePlace.RefineBody(
    dryRun = None,
    refresh = None,
    limit = None
  )
  private val person = Principal.Person(Id.v7[User](Instant.EPOCH, Id.Random(high = 1L, low = 2L)))

  private val everyone = new Authorizer.Policy:
    def permits(principal: Principal): Set[Grant.Name] = Set(Grant.CatalogueRead.name)

  private val landId: Place.Id = Place.Id.lifted("zz_land")
  private val hillId: Place.Id = Place.Id.lifted("zz_hill")

  private val pointCodec: Event.Geometry.Codec = new Event.Geometry.Codec:
    def parse(document: Event.Geometry) = fail("the place controller fixture has no finding geometries")
    def outline(document: Event.Geometry, tolerance: EventService.GeoTolerance) = fail(
      "the place controller fixture has no outlines"
    )
    def point(at: Place.Point) = Event.Geometry.lift.carried(PlaceService.pointGeometry(at))

  private def place(id: Place.Id, label: String, kind: String, period: Place.Period): Place =
    Place(
      id = id,
      label = Place.Label.lifted(label),
      kind = Place.Kind.lifted(kind),
      geometry = None,
      period = period,
      source = None,
      properties = None,
      importSource = None
    )

  private def service: PlaceService = serviceWith(Place.Period(start = None, end = None))

  private def serviceWith(partOf: Place.Period): PlaceService =
    val state = SharedState(
      CatalogueState(
        places = Map(
          landId -> place(
            id = landId,
            label = "Zzland",
            kind = "region",
            period = Place.Period(start = Some(Year(-2000L)), end = Some(Year(-1000L)))
          ),
          hillId -> place(
            id = hillId,
            label = "Zzhill",
            kind = "site",
            period = Place.Period(start = Some(Year(-1650L)), end = Some(Year(-1180L)))
          )
        ),
        names = Vector(
          Place.Name(
            placeId = hillId,
            name = Place.Name.Value.lifted("Zzhill Höyük"),
            lang = Some(Place.Name.Lang("tr")),
            period = Place.Period(start = None, end = None),
            manual = Place.Name.Manual.lifted(raw = true),
            importSource = Place.Name.ImportSource.lifted(""),
            importRef = Place.Name.ImportRef.lifted(""),
            importVersion = None,
            citation = None
          )
        ),
        relations = Vector(
          Place.Relation(
            childId = hillId,
            parentId = landId,
            kind = Place.Relation.Kind.lifted("part_of"),
            period = partOf
          )
        ),
        footprints = Vector.empty,
        links = Vector.empty,
        overrides = Vector.empty,
        aliases = Map(Place.Alias.Alias.lifted("zz_old_hill") -> hillId),
        removals = Set.empty,
        placements = Set("zzf1" -> hillId),
        types = Vector.empty,
        descriptions = Vector.empty,
        counts = Map.empty
      )
    )
    PlaceService.InMemory(
      state,
      pointCodec,
      GazetteerService.ToleranceKm(10.0),
      candidates = Place.Search.Candidates(200)
    )

  private def controllers: PlacesControllers = controllersOver(service)

  private def controllersOver(places: PlaceService): PlacesControllers =
    PlacesControllers(
      places = places,
      limits = PlacesControllers.Limits(
        search = PlacesControllers.Limits.Search(20),
        children = PlacesControllers.Limits.Children(200),
        tree = PlacesControllers.Limits.Tree(500),
        treeDepth = PlacesControllers.Limits.TreeDepth(6),
        geoMax = PlacesControllers.Limits.GeoMax(2000),
        maxPage = PlacesControllers.Limits.MaxPage(500)
      )
    )

  private def handlers: PlacesHandlers = PlacesHandlers(controllers, Authorizer(everyone))

  test("search answers wire hits ordered by findings, with the configured default limit"):
    given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
    val found = controllers.search(None, None, None)
    assertEquals(found.map(_.map(hit => hit.id.shown)), Right(Vector("zz_hill", "zz_land")))
    assertEquals(found.map(_.head.findings.shown), Right("1"))

  test("search narrows by the asked text and the asked year"):
    given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
    def found(query: Option[PlacesOperations.Query], asOf: Option[WireYear]) =
      controllers.search(query, asOf, None).map(_.map(hit => hit.id.shown))
    assertEquals(found(query = Some(PlacesOperations.Query("Zzhill")), asOf = None), Right(Vector("zz_hill")))
    assertEquals(found(query = None, asOf = Some(WireYear(-1100L))), Right(Vector("zz_land")))

  test("geo refuses an unknown pick with UnknownPick, listing the known ones"):
    given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
    val refused = controllers.geo(
      kind = None,
      asOf = None,
      limit = None,
      from = None,
      to = None,
      pick = Some(PlacesOperations.Pick("nonsense"))
    )
    val problem = refused.left.toOption.flatMap(_.toVector.headOption)
    assertEquals(
      problem.map {
        case Place.Problem.UnknownPick(raw, known) => (Place.Malformed.rawOf(raw), known.map(Place.Malformed.rawOf))
        case other                                 => fail(s"expected UnknownPick, got ${other.toString}")
      },
      Some(("nonsense", Vector("mid", "start", "end", "earliest", "latest")))
    )

  test("geo resolves a window with pick=latest into Within and answers GeoJSON"):
    given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
    val answered = controllers.geo(
      kind = None,
      asOf = None,
      limit = None,
      from = Some(WireYear(-1700L)),
      to = Some(WireYear(-1100L)),
      pick = Some(PlacesOperations.Pick("latest"))
    )
    assert(answered.isRight, answered.toString)
    assert(answered.toOption.get.shown.contains("\"type\":\"FeatureCollection\""), answered.toString)

  test("show resolves an alias and fills the counts when asked"):
    val shown = handlers.answer(PlacesOperations.Show, (WirePlace.Id("zz_old_hill"), None, Some(true)), person)
    assert(shown.isRight, shown.toString)
    val detail = shown.toOption.get
    assertEquals(detail.place.id.shown, "zz_hill")
    assertEquals(detail.parents.map(_.id.shown), Vector("zz_land"))
    assertEquals(detail.counts.map(_.findings.shown), Some("1"))

  test("children, tree and show read the hierarchy as of the asked year"):
    given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
    val dated = controllersOver(serviceWith(Place.Period(start = Some(Year(-1600L)), end = Some(Year(-1300L)))))
    val inside = Some(WireYear(-1400L))
    val after = Some(WireYear(-1200L))
    def children(year: Option[WireYear]) =
      dated.children(WirePlace.Id("zz_land"), year).map(_.map(_.id.shown))
    def tree(year: Option[WireYear]) =
      dated.tree(WirePlace.Id("zz_land"), year, None).map(_.map(_.id.shown))
    def parents(year: Option[WireYear]) =
      dated.show(WirePlace.Id("zz_hill"), year, None).map(_.parents.map(_.id.shown))
    assertEquals(children(inside), Right(Vector("zz_hill")))
    assertEquals(children(after), Right(Vector.empty))
    assert(tree(inside).exists(_.contains("zz_hill")), tree(inside).toString)
    assert(tree(after).exists(!_.contains("zz_hill")), tree(after).toString)
    assertEquals(parents(inside), Right(Vector("zz_land")))
    assertEquals(parents(after), Right(Vector.empty))

  test("names answers the manual names of one place, in wire shape"):
    val answered = handlers.answer(PlacesOperations.Names, Some(WirePlace.Id("zz_hill")), person)
    assert(answered.isRight, answered.toString)
    val names = answered.toOption.get
    assertEquals(
      names.map(n => (n.placeId.shown, n.name.shown, n.lang.shown)),
      Vector(("zz_hill", "Zzhill Höyük", "tr"))
    )

  test("a search limit of zero or less means the configured search-limit, and any limit is capped at max-page"):
    given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
    val all = controllers.search(None, None, None)
    assertEquals(all.map(_.map(hit => hit.id.shown)), Right(Vector("zz_hill", "zz_land")))
    assertEquals(
      controllers.search(None, None, Some(PlacesOperations.Limit(0))).map(_.size),
      Right(2),
      "limit=0 answers the configured default, not one row"
    )
    assertEquals(
      controllers.search(None, None, Some(PlacesOperations.Limit(-3))).map(_.size),
      Right(2),
      "a negative limit answers the configured default too"
    )
    assertEquals(controllers.search(None, None, Some(PlacesOperations.Limit(1))).map(_.size), Right(1))
    val capped = PlacesControllers(
      places = service,
      limits = PlacesControllers.Limits(
        search = PlacesControllers.Limits.Search(20),
        children = PlacesControllers.Limits.Children(200),
        tree = PlacesControllers.Limits.Tree(500),
        treeDepth = PlacesControllers.Limits.TreeDepth(6),
        geoMax = PlacesControllers.Limits.GeoMax(2000),
        maxPage = PlacesControllers.Limits.MaxPage(1)
      )
    )
    assertEquals(
      capped.search(None, None, Some(PlacesOperations.Limit(1000))).map(_.size),
      Right(1),
      "capped at max-page"
    )
    assertEquals(capped.search(None, None, None).map(_.size), Right(1), "the default is capped too")
    assertEquals(
      capped.children(WirePlace.Id("zz_land"), None).map(_.size),
      Right(1),
      "children are capped at max-page too"
    )

  private def assertRefusedByPermission[A](answer: Either[Problems, A], grant: Grant[?], what: String = ""): Unit =
    val problem = answer.left.toOption
      .flatMap(_.toVector.headOption)
      .getOrElse(fail(s"$what expected a refusal, got a success"))
    problem match
      case Grant.Problem.NotPermitted(_, name) =>
        assertEquals(name, grant.name, s"$what the refusal names the missing grant")
        assertEquals(problem.outcome, Outcome.Refused, s"$what the refusal is the permission one (403 Refused)")
      case other => fail(s"$what expected NotPermitted, got " + other.toString)

  test("a reader without catalogue.read is refused by the authorizer with the permission problem"):
    val nobody = new Authorizer.Policy:
      def permits(principal: Principal): Set[Grant.Name] = Set.empty
    val refused = PlacesHandlers(controllers, Authorizer(nobody))
      .answer(PlacesOperations.Search, (None, None, None), person)
    assertRefusedByPermission(refused, Grant.CatalogueRead)

  private def writer = new Authorizer.Policy:
    def permits(principal: Principal): Set[Grant.Name] =
      Set(Grant.CatalogueRead.name, Grant.CatalogueWrite.name)

  private def writeHandlers: PlacesHandlers = PlacesHandlers(controllers, Authorizer(writer))

  private def problemOf[A](answer: Either[Problems, A]): Place.Problem =
    answer.left.toOption
      .flatMap(_.toVector.headOption)
      .collect { case problem: Place.Problem => problem }
      .getOrElse(fail("expected a place refusal"))

  private def refusedCase[A](answer: Either[Problems, A]): String =
    problemOf(answer) match
      case Place.Problem.Missing(_)                 => "Missing"
      case Place.Problem.UnknownPick(_, _)          => "UnknownPick"
      case Place.Problem.NotAYear(_, _)             => "NotAYear"
      case Place.Problem.MissingField(_)            => "MissingField"
      case Place.Problem.UnknownKind(_, _)          => "UnknownKind"
      case Place.Problem.MalformedId(_)             => "MalformedId"
      case Place.Problem.PointOutOfRange(_, _)      => "PointOutOfRange"
      case Place.Problem.InvertedPeriod(_, _)       => "InvertedPeriod"
      case Place.Problem.Claimed(_, _)              => "Claimed"
      case Place.Problem.AlreadyExists(_)           => "AlreadyExists"
      case Place.Problem.Aliased(_, _)              => "Aliased"
      case Place.Problem.MissingName(_, _, _, _, _) => "MissingName"
      case Place.Problem.NameByHand(_, _, _)        => "NameByHand"
      case Place.Problem.PointOnly(_, _)            => "PointOnly"
      case Place.Problem.Referred(_, _, _)          => "Referred"
      case Place.Problem.NoOverride(_, _)           => "NoOverride"
      case Place.Problem.Inconsistent(_)            => "Inconsistent"
      case Place.Problem.TooLong(_, _, _)           => "TooLong"
      case Place.Problem.BadLang(_)                 => "BadLang"

  private def addBody(
      label: WirePlace.Label = WirePlace.Label("Zznew"),
      kind: WirePlace.Kind = WirePlace.Kind("site"),
      lon: WirePlace.Lon = WirePlace.Lon(35.5),
      lat: WirePlace.Lat = WirePlace.Lat(39.2),
      source: WirePlace.Source = WirePlace.Source("hand"),
      id: Option[WirePlace.Id] = None,
      names: Option[Vector[WirePlace.Name]] = None,
      lang: Option[WirePlace.Lang] = None,
      periodStart: Option[WireYear],
      periodEnd: Option[WireYear]
  ): WirePlace.AddBody = WirePlace.AddBody(
    label = label,
    kind = kind,
    lon = lon,
    lat = lat,
    source = source,
    id = id,
    names = names,
    lang = lang,
    periodStart = periodStart,
    periodEnd = periodEnd
  )

  private def overrideBody(
      kind: Option[WirePlace.Kind] = None,
      periodStart: Option[WireYear],
      periodEnd: Option[WireYear],
      pointLat: Option[WirePlace.Lat] = None,
      pointLon: Option[WirePlace.Lon] = None,
      reason: Option[WirePlace.Reason] = None,
      reset: Option[WirePlace.Reset] = None
  ): WirePlace.OverrideBody = WirePlace.OverrideBody(
    kind = kind,
    periodStart = periodStart,
    periodEnd = periodEnd,
    pointLat = pointLat,
    pointLon = pointLon,
    reason = reason,
    reset = reset
  )

  test(
    "a reader without catalogue.write gets the permission problem (403 Refused) from every one of the eight write operations, on places that exist"
  ):
    val nameBody = WirePlace.NameBody(name = WirePlace.Name("Zzhill"), lang = Some(WirePlace.Lang("en")))
    val calls: Vector[(String, Either[Problems, ?])] = Vector(
      ("add_place", handlers.answer(PlacesOperations.AddPlace, addBody(periodStart = None, periodEnd = None), person)),
      ("place_name_add", handlers.answer(PlacesOperations.NameAdd, (WirePlace.Id("zz_hill"), nameBody), person)),
      ("place_name_remove", handlers.answer(PlacesOperations.NameRemove, (WirePlace.Id("zz_hill"), nameBody), person)),
      (
        "place_override",
        handlers.answer(
          PlacesOperations.Override,
          (WirePlace.Id("zz_hill"), overrideBody(periodStart = None, periodEnd = None)),
          person
        )
      ),
      (
        "place_merge",
        handlers.answer(
          PlacesOperations.Merge,
          (
            WirePlace.Id("zz_hill"),
            WirePlace.MergeBody(into = WirePlace.Id("zz_land"), reason = Some(WirePlace.Reason("same place")))
          ),
          person
        )
      ),
      (
        "place_remove",
        handlers.answer(
          PlacesOperations.Remove,
          (WirePlace.Id("zz_hill"), WirePlace.RemoveBody(reason = Some(WirePlace.Reason("duplicate")))),
          person
        )
      ),
      (
        "place_rename",
        handlers.answer(
          PlacesOperations.Rename,
          (WirePlace.Id("zz_hill"), WirePlace.RenameBody(to = WirePlace.Id("zz_fresh"))),
          person
        )
      ),
      ("site_types_refine", handlers.answer(PlacesOperations.SiteTypesRefine, refinementRequest, person))
    )
    assertEquals(calls.size, 8)
    calls.foreach((name, call) => assertRefusedByPermission(call, Grant.CatalogueWrite, what = s"$name:"))

  test("a point override without a reason is refused as MissingField(reason), as master's input was"):
    given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
    val hill = WirePlace.Id("zz_hill")
    assertEquals(
      refusedCase(
        controllers.setOverride(
          hill,
          overrideBody(
            pointLat = Some(WirePlace.Lat(39.25)),
            pointLon = Some(WirePlace.Lon(35.55)),
            periodStart = None,
            periodEnd = None
          )
        )
      ),
      "MissingField"
    )
    val withReason = writeHandlers.answer(
      PlacesOperations.Override,
      (
        hill,
        overrideBody(
          pointLat = Some(WirePlace.Lat(39.25)),
          pointLon = Some(WirePlace.Lon(35.55)),
          reason = Some(WirePlace.Reason("the harbour survey")),
          periodStart = None,
          periodEnd = None
        )
      ),
      person
    )
    assert(withReason.isRight, withReason.toString)
    assertEquals(withReason.toOption.get.latAfter.map(_.shown), Some("39.25"))

  test("a one-sided override period changes only that bound, as master's hasLo/hasHi SQL does"):
    val h = writeHandlers
    val startOnly = h.answer(
      PlacesOperations.Override,
      (WirePlace.Id("zz_hill"), overrideBody(periodStart = Some(WireYear(-1500L)), periodEnd = None)),
      person
    )
    assert(startOnly.isRight, startOnly.toString)
    assertEquals(startOnly.toOption.get.periodAfter.shown, "from 1500 BCE")
    val thenEnd = h.answer(
      PlacesOperations.Override,
      (WirePlace.Id("zz_hill"), overrideBody(periodStart = None, periodEnd = Some(WireYear(-1200L)))),
      person
    )
    assert(thenEnd.isRight, thenEnd.toString)
    assertEquals(thenEnd.toOption.get.periodAfter.shown, "1500 BCE–1200 BCE")

  test("a reader without catalogue.write is refused; a writer adds a point place under a derived id"):
    val refused = handlers.answer(PlacesOperations.AddPlace, addBody(periodStart = None, periodEnd = None), person)
    assertRefusedByPermission(refused, Grant.CatalogueWrite, what = "add_place by a reader:")
    val answered = writeHandlers.answer(
      PlacesOperations.AddPlace,
      addBody(periodStart = Some(WireYear(-1500L)), periodEnd = Some(WireYear(-1400L))),
      person
    )
    assert(answered.isRight, answered.toString)
    val summary = answered.toOption.get
    assertEquals(summary.id.shown, "local_zznew")
    assertEquals(summary.kind.shown, "site")
    assertEquals(summary.periodStart.map(_.shown), Some("-1500"))
    assertEquals(summary.periodEnd.map(_.shown), Some("-1400"))

  test("add honours an explicit id and validates its body before touching the service"):
    given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
    val explicit =
      controllers.addPlace(addBody(id = Some(WirePlace.Id("zz_new")), periodStart = None, periodEnd = None))
    assertEquals(explicit.map(_.id.shown), Right("zz_new"))
    assertEquals(
      refusedCase(controllers.addPlace(addBody(label = WirePlace.Label("   "), periodStart = None, periodEnd = None))),
      "MissingField"
    )
    assertEquals(
      refusedCase(controllers.addPlace(addBody(kind = WirePlace.Kind("castle"), periodStart = None, periodEnd = None))),
      "UnknownKind"
    )
    assertEquals(
      refusedCase(
        controllers.addPlace(addBody(id = Some(WirePlace.Id("ZZ Bad")), periodStart = None, periodEnd = None))
      ),
      "MalformedId"
    )
    assertEquals(
      refusedCase(controllers.addPlace(addBody(lat = WirePlace.Lat(91.0), periodStart = None, periodEnd = None))),
      "PointOutOfRange"
    )
    assertEquals(
      refusedCase(
        controllers.addPlace(addBody(periodStart = Some(WireYear(-1400L)), periodEnd = Some(WireYear(-1500L))))
      ),
      "InvertedPeriod"
    )
    assertEquals(
      refusedCase(
        controllers.addPlace(
          addBody(
            names = Some(
              Vector(
                WirePlace.Name(
                  "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
                )
              )
            ),
            periodStart = None,
            periodEnd = None
          )
        )
      ),
      "TooLong"
    )
    assertEquals(
      refusedCase(
        controllers.addPlace(addBody(lang = Some(WirePlace.Lang("english")), periodStart = None, periodEnd = None))
      ),
      "BadLang"
    )

  test("name add and remove answer NameChanged through the write grant"):
    val h = writeHandlers
    val body = WirePlace.NameBody(name = WirePlace.Name("Zzhill"), lang = Some(WirePlace.Lang("en")))
    val added = h.answer(PlacesOperations.NameAdd, (WirePlace.Id("zz_hill"), body), person)
    assert(added.isRight, added.toString)
    assertEquals(added.toOption.get.name.shown, "Zzhill")
    assertEquals(added.toOption.get.added.shown, "true")
    val removed = h.answer(PlacesOperations.NameRemove, (WirePlace.Id("zz_hill"), body), person)
    assert(removed.isRight, removed.toString)
    assertEquals(removed.toOption.get.added.shown, "false")

  test("a name's language is trimmed and lower-cased; an absent or blank one answers as the empty lang"):
    val h = writeHandlers
    val hill = WirePlace.Id("zz_hill")
    val tepe = WirePlace.NameBody(name = WirePlace.Name("Zzhill Tepe"), lang = Some(WirePlace.Lang(" EN ")))
    val tell = WirePlace.NameBody(name = WirePlace.Name("Zzhill Tell"), lang = None)
    val blankTell = WirePlace.NameBody(name = WirePlace.Name("Zzhill Tell"), lang = Some(WirePlace.Lang("   ")))
    assertEquals(h.answer(PlacesOperations.NameAdd, (hill, tepe), person).map(_.lang.shown), Right("en"))
    assertEquals(
      h.answer(PlacesOperations.NameAdd, (hill, tell), person).map(c => (c.lang.shown, c.changed.shown)),
      Right(("", "true"))
    )
    assertEquals(
      h.answer(PlacesOperations.NameAdd, (hill, blankTell), person).map(c => (c.lang.shown, c.changed.shown)),
      Right(("", "false"))
    )
    assertEquals(
      h.answer(PlacesOperations.Names, Some(hill), person).map(_.map(n => (n.name.shown, n.lang.shown)).toSet),
      Right(Set(("Zzhill Höyük", "tr"), ("Zzhill Tepe", "en"), ("Zzhill Tell", "")))
    )
    assertEquals(h.answer(PlacesOperations.NameRemove, (hill, blankTell), person).map(_.lang.shown), Right(""))

  test("override refuses half a point, reset mixed with fields, and an empty edit; accepts a kind and a reset"):
    given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
    val hill = WirePlace.Id("zz_hill")
    assertEquals(
      refusedCase(
        controllers
          .setOverride(hill, overrideBody(pointLat = Some(WirePlace.Lat(39.5)), periodStart = None, periodEnd = None))
      ),
      "Inconsistent"
    )
    assertEquals(
      refusedCase(
        controllers.setOverride(
          hill,
          overrideBody(
            kind = Some(WirePlace.Kind("feature")),
            reset = Some(WirePlace.Reset(literal = true)),
            periodStart = None,
            periodEnd = None
          )
        )
      ),
      "Inconsistent"
    )
    assertEquals(
      refusedCase(controllers.setOverride(hill, overrideBody(periodStart = None, periodEnd = None))),
      "Inconsistent"
    )
    val h = writeHandlers
    val put = h.answer(
      PlacesOperations.Override,
      (hill, overrideBody(kind = Some(WirePlace.Kind("feature")), periodStart = None, periodEnd = None)),
      person
    )
    assert(put.isRight, put.toString)
    assertEquals(put.toOption.get.kindAfter.shown, "feature")
    assertEquals(put.toOption.get.reset.shown, "false")
    val reset =
      h.answer(
        PlacesOperations.Override,
        (hill, overrideBody(reset = Some(WirePlace.Reset(literal = true)), periodStart = None, periodEnd = None)),
        person
      )
    assert(reset.isRight, reset.toString)
    assertEquals(reset.toOption.get.reset.shown, "true")
    assertEquals(reset.toOption.get.kindAfter.shown, "site")

  test("merge, remove and rename answer through the write grant"):
    val h = writeHandlers
    val added = h.answer(
      PlacesOperations.AddPlace,
      addBody(id = Some(WirePlace.Id("zz_new")), periodStart = None, periodEnd = None),
      person
    )
    assert(added.isRight, added.toString)
    val merged = h.answer(
      PlacesOperations.Merge,
      (
        WirePlace.Id("zz_new"),
        WirePlace.MergeBody(into = WirePlace.Id("zz_land"), reason = Some(WirePlace.Reason("same place")))
      ),
      person
    )
    assert(merged.isRight, merged.toString)
    assertEquals(merged.toOption.get.into.map(_.shown), Some("zz_land"))
    val again = h.answer(
      PlacesOperations.AddPlace,
      addBody(id = Some(WirePlace.Id("zz_tmp")), periodStart = None, periodEnd = None),
      person
    )
    assert(again.isRight, again.toString)
    val removed = h.answer(
      PlacesOperations.Remove,
      (WirePlace.Id("zz_tmp"), WirePlace.RemoveBody(reason = Some(WirePlace.Reason("duplicate")))),
      person
    )
    assert(removed.isRight, removed.toString)
    val third = h.answer(
      PlacesOperations.AddPlace,
      addBody(id = Some(WirePlace.Id("zz_old")), periodStart = None, periodEnd = None),
      person
    )
    assert(third.isRight, third.toString)
    val renamed = h.answer(
      PlacesOperations.Rename,
      (WirePlace.Id("zz_old"), WirePlace.RenameBody(to = WirePlace.Id("zz_fresh"))),
      person
    )
    assert(renamed.isRight, renamed.toString)
    assertEquals(renamed.toOption.get.from.shown, "zz_old")
    assertEquals(renamed.toOption.get.to.shown, "zz_fresh")
    assertEquals(renamed.toOption.get.rewritten, Vector.empty)

  test("site-types refine requires a writer and a registered refinement runner"):
    val refused = handlers.answer(PlacesOperations.SiteTypesRefine, refinementRequest, person)
    assertRefusedByPermission(refused, Grant.CatalogueWrite, what = "site_types_refine by a reader:")
    val answered = writeHandlers.answer(PlacesOperations.SiteTypesRefine, refinementRequest, person)
    assert(answered.isLeft, answered.toString)
