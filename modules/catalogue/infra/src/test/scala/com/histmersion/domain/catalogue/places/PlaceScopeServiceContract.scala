package com.histmersion.domain.catalogue.places

import com.histmersion.domain.catalogue.CatalogueState
import com.histmersion.domain.kernel.time.{Period, Year}
import munit.FunSuite

abstract class PlaceScopeServiceContract extends FunSuite:
  protected def withService[A](seeded: CatalogueState)(use: PlaceScopeService => A): A

  private val levant = Place.Id("zq-levant")
  private val canaan = Place.Id("zq-canaan")
  private val ugarit = Place.Id("zq-ugarit")
  private val byblos = Place.Id("zq-byblos")
  private val imported = Place.Id("zq-imported")
  private val belowImported = Place.Id("zq-below-imported")
  private val formerLevant = Place.Id("zq-old-levant")

  private def curated(id: Place.Id, label: Place.Label): (Place.Id, Place) =
    id -> Place(id = id, label = label, provenance = Place.Provenance.Curated)

  private val always = Place.Span(start = None, end = None)
  private val lateBronze = Place.Span(start = Some(Year(-1550L)), end = Some(Year(-1200L)))
  private val ironAge = Place.Span(start = Some(Year(-1000L)), end = None)

  private def relation(child: Place.Id, parent: Place.Id, span: Place.Span): Place.Relation =
    Place.Relation(child = child, parent = parent, span = span)

  private val catalogue = CatalogueState(
    places = Map(
      curated(levant, Place.Label("Levant")),
      curated(canaan, Place.Label("Canaan")),
      curated(ugarit, Place.Label("Ugarit")),
      curated(byblos, Place.Label("Byblos")),
      imported -> Place(id = imported, label = Place.Label("Imported"), provenance = Place.Provenance.Imported),
      curated(belowImported, Place.Label("Below an imported place"))
    ),
    renamed = Map(formerLevant -> levant),
    relations = Vector(
      relation(child = canaan, parent = levant, span = always),
      relation(child = ugarit, parent = canaan, span = lateBronze),
      relation(child = byblos, parent = canaan, span = ironAge),
      relation(child = levant, parent = byblos, span = ironAge),
      relation(child = imported, parent = levant, span = always),
      relation(child = belowImported, parent = imported, span = always)
    ),
    names = Map(
      levant -> Vector(Place.Name("Levant"), Place.Name("Eastern Mediterranean coast")),
      ugarit -> Vector(Place.Name("Ugarit"), Place.Name("Ras Shamra")),
      byblos -> Vector(Place.Name("Byblos"), Place.Name("Gebal")),
      canaan -> Vector(Place.Name("Canaan")),
      belowImported -> Vector(Place.Name("Byblos"))
    ),
    contested = Set(canaan),
    kinds = Map(ugarit -> Place.Kind("settlement"), canaan -> Place.Kind.polity),
    spans = Map(canaan -> lateBronze, byblos -> ironAge),
    withdrawn = Set(belowImported)
  )

  test("a gazetteer slice is the places asked with every place they are part of, and the relations among them"):
    withService(catalogue) { places =>
      assertEquals(
        places.gazetteer(Vector(ugarit, Place.Id("zq-none"), ugarit)),
        Right(
          Place.Gazetteer(
            nodes = Vector(
              Place.Node(
                id = byblos,
                label = Place.Label("Byblos"),
                kind = Place.Kind.region,
                bounds = Place.Bounds.of(ironAge),
                standing = Place.Standing.Settled,
                withdrawal = Place.Withdrawal.Current
              ),
              Place.Node(
                id = canaan,
                label = Place.Label("Canaan"),
                kind = Place.Kind.polity,
                bounds = Place.Bounds.of(lateBronze),
                standing = Place.Standing.Contested,
                withdrawal = Place.Withdrawal.Current
              ),
              Place.Node(
                id = levant,
                label = Place.Label("Levant"),
                kind = Place.Kind.region,
                bounds = Place.Bounds.open,
                standing = Place.Standing.Settled,
                withdrawal = Place.Withdrawal.Current
              ),
              Place.Node(
                id = ugarit,
                label = Place.Label("Ugarit"),
                kind = Place.Kind("settlement"),
                bounds = Place.Bounds.open,
                standing = Place.Standing.Settled,
                withdrawal = Place.Withdrawal.Current
              )
            ),
            links = Vector(
              Place.Link(child = byblos, parent = canaan, bounds = Place.Bounds.of(ironAge)),
              Place.Link(child = canaan, parent = levant, bounds = Place.Bounds.open),
              Place.Link(child = levant, parent = byblos, bounds = Place.Bounds.of(ironAge)),
              Place.Link(child = ugarit, parent = canaan, bounds = Place.Bounds.of(lateBronze))
            )
          )
        )
      )
      assertEquals(places.gazetteer(Vector.empty), Right(Place.Gazetteer.empty))
    }

  test("a withdrawn place is in the slice as withdrawn; a place no one names is not"):
    withService(catalogue) { places =>
      assertEquals(
        places
          .gazetteer(Vector(belowImported))
          .map(_.nodes.map(node => node.id -> node.withdrawal)),
        Right(
          Vector(
            belowImported -> Place.Withdrawal.Withdrawn,
            byblos -> Place.Withdrawal.Current,
            canaan -> Place.Withdrawal.Current,
            imported -> Place.Withdrawal.Current,
            levant -> Place.Withdrawal.Current
          )
        )
      )
    }

  test("a node roots a tree when it is a region, polity or continent, current, and its label certain"):
    def rooting(label: Place.Label, kind: Place.Kind, withdrawal: Place.Withdrawal): Place.Rooting =
      Place
        .Node(
          id = levant,
          label = label,
          kind = kind,
          bounds = Place.Bounds.open,
          standing = Place.Standing.Settled,
          withdrawal = withdrawal
        )
        .rooting
    val current = Place.Withdrawal.Current
    assertEquals(rooting(Place.Label("Levant"), Place.Kind.region, current), Place.Rooting.Eligible)
    assertEquals(rooting(Place.Label("Levant"), Place.Kind.continent, current), Place.Rooting.Eligible)
    assertEquals(rooting(Place.Label("Hatti"), Place.Kind.polity, current), Place.Rooting.Eligible)
    assertEquals(rooting(Place.Label("Levant"), Place.Kind("site"), current), Place.Rooting.Ineligible)
    assertEquals(
      rooting(Place.Label("Levant"), Place.Kind.polity, Place.Withdrawal.Withdrawn),
      Place.Rooting.Ineligible
    )
    assertEquals(rooting(Place.Label(" *Levant"), Place.Kind.region, current), Place.Rooting.Ineligible)
    assertEquals(rooting(Place.Label("Levant?"), Place.Kind.region, current), Place.Rooting.Ineligible)
    assertEquals(rooting(Place.Label("Withdrawn: Levant"), Place.Kind.region, current), Place.Rooting.Ineligible)

  test("bounds close only when both ends are known, ordered; a year 0 is a bound like any other"):
    assertEquals(
      Place.Bounds.of(lateBronze).closed,
      Some((Place.Moment(-1550L), Place.Moment(-1200L)))
    )
    assertEquals(
      Place.Bounds(start = Some(Place.Moment(0L)), end = Some(Place.Moment(-30L))).closed,
      Some((Place.Moment(-30L), Place.Moment(0L)))
    )
    assertEquals(Place.Bounds.of(ironAge).closed, None)
    assertEquals(Place.Bounds.open.closed, None)

  test("a whole name calls the place it names, ignoring case, one whose label it is first, then by id"):
    withService(catalogue) { places =>
      assertEquals(
        places.called(
          Vector(
            Place.Name("gebal"),
            Place.Name("byblos"),
            Place.Name("CANAAN"),
            Place.Name("Ras"),
            Place.Name("Levant")
          )
        ),
        Right(
          Map(
            Place.Name("gebal") -> Place.Called(id = byblos, standing = Place.Standing.Settled),
            Place.Name("byblos") -> Place.Called(id = byblos, standing = Place.Standing.Settled),
            Place.Name("CANAAN") -> Place.Called(id = canaan, standing = Place.Standing.Contested),
            Place.Name("Levant") -> Place.Called(id = levant, standing = Place.Standing.Settled)
          )
        )
      )
      assertEquals(places.called(Vector.empty), Right(Map.empty))
    }

  test("a name part finds every place with a name holding it, ignoring case, and a wildcard is literal"):
    withService(catalogue) { places =>
      assertEquals(
        places.named(Vector(Place.Name("RAS"), Place.Name("a"), Place.Name("50%"), Place.Name("ras"))),
        Right(
          Map(
            Place.Name("RAS") -> Vector(ugarit),
            Place.Name("ras") -> Vector(ugarit),
            Place.Name("a") -> Vector(byblos, canaan, levant, ugarit),
            Place.Name("50%") -> Vector.empty
          )
        )
      )
      assertEquals(places.named(Vector.empty), Right(Map.empty))
    }

  test("places are labelled in label order, unknown ids left out"):
    withService(catalogue) { places =>
      assertEquals(
        places.labelled(Vector(ugarit, levant, Place.Id("zq-none"), byblos, ugarit)).map(_.map(_.label)),
        Right(Vector(Place.Label("Byblos"), Place.Label("Levant"), Place.Label("Ugarit")))
      )
    }

  private def bronzeAgeCollapse: Period =
    Period.from(start = Year(-1250L), end = Year(-1150L)).getOrElse(fail("a period that ends after it starts"))

  test("a place reaches itself and every curated place below it, through cycles, in id order"):
    withService(catalogue) { places =>
      assertEquals(
        places.scopeOf(Vector(levant), None),
        Right(
          Place.Scope(
            Map(
              levant -> Place.Scope.Reach(
                place = levant,
                label = Place.Label("Levant"),
                within = Vector(byblos, canaan, levant, ugarit)
              )
            )
          )
        )
      )
    }

  test("a period follows only the relations it meets"):
    withService(catalogue) { places =>
      assertEquals(
        places.scopeOf(Vector(levant), Some(bronzeAgeCollapse)).map(_.within(levant)),
        Right(Some(Vector(canaan, levant, ugarit)))
      )
    }

  test("an old id stands for the place it was renamed to, and keeps its own key"):
    withService(catalogue) { places =>
      assertEquals(
        places
          .scopeOf(Vector(formerLevant), Some(bronzeAgeCollapse))
          .map(scope => (scope.labelOf(formerLevant), scope.within(formerLevant))),
        Right((Some(Place.Label("Levant")), Some(Vector(canaan, levant, ugarit))))
      )
    }

  test("an imported place asked for reaches the curated places below it; no other scope descends into it"):
    withService(catalogue) { places =>
      assertEquals(
        places.scopeOf(Vector(imported, ugarit), None).map(scope => (scope.within(imported), scope.within(ugarit))),
        Right((Some(Vector(belowImported, imported)), Some(Vector(ugarit))))
      )
    }

  test("a word that is no place has no scope, and asking twice is asking once"):
    withService(catalogue) { places =>
      assertEquals(
        places.scopeOf(Vector(Place.Id("Mycenae"), ugarit, ugarit), None).map(_.reaches.keySet),
        Right(Set(ugarit))
      )
      assertEquals(places.scopeOf(Vector.empty, None), Right(Place.Scope.empty))
    }
