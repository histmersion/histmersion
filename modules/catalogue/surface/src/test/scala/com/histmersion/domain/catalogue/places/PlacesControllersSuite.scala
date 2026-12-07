package com.histmersion.domain.catalogue.places

import com.histmersion.api.catalogue.places.{Place as WirePlace, PlacesOperations}
import com.histmersion.api.kernel.time.Year as WireYear
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.grant.Granted
import com.histmersion.domain.kernel.principal.{Principal, User}
import com.histmersion.domain.kernel.time.Year
import com.histmersion.kernel.boundary.text.Show.shown
import com.histmersion.operations.grant.{Authorizer, Grant}
import java.time.Instant
import java.util.concurrent.atomic.AtomicReference
import munit.FunSuite

final class PlacesControllersSuite extends FunSuite:
  private val person = Principal.Person(Id.v7[User](Instant.EPOCH, Id.Random(high = 1L, low = 2L)))

  private val everyone = new Authorizer.Policy:
    def permits(principal: Principal): Set[Grant.Name] = Set(Grant.CatalogueRead.name)

  private val landId: Place.Id = Place.Id.lifted("zz_land")
  private val hillId: Place.Id = Place.Id.lifted("zz_hill")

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

  private def service: PlaceService =
    val state = AtomicReference(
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
            lang = Place.Name.Lang.lifted("tr"),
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
            period = Place.Period(start = None, end = None)
          )
        ),
        footprints = Vector.empty,
        links = Vector.empty,
        overrides = Vector.empty,
        aliases = Map(Place.Alias.Alias.lifted("zz_old_hill") -> hillId),
        removals = Set.empty,
        placements = Map("zzf1" -> hillId),
        types = Vector.empty,
        descriptions = Vector.empty,
        counts = Map.empty
      )
    )
    PlaceService.InMemory(state)

  private def controllers: PlacesControllers =
    PlacesControllers(
      places = service,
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

  test("a reader without catalogue.read is refused by the authorizer"):
    val nobody = new Authorizer.Policy:
      def permits(principal: Principal): Set[Grant.Name] = Set.empty
    val refused = PlacesHandlers(controllers, Authorizer(nobody))
      .answer(PlacesOperations.Search, (None, None, None), person)
    assert(refused.isLeft, refused.toString)
