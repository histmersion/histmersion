package com.histmersion
package domain.catalogue.places

import munit.FunSuite

abstract class PictureEquivalentsContract extends FunSuite:
  protected def fixture[A](use: PictureEquivalentsService => A): A

  test("pictures use aliases, exact Wikidata links and same-name point equivalents in code-point order"):
    fixture { service =>
      assertEquals(
        service.equivalents(Place.Id("zz_site"), PictureEquivalentsService.Kilometres(3.0)),
        Right(
          PictureEquivalentsService.Equivalents(
            Vector(Place.Id("wikidata_q9"), Place.Id("zz_A"), Place.Id("zz_site"), Place.Id("zz_é"), Place.Id("zz_😀")),
            Vector(
              PictureEquivalentsService.Item("Q10"),
              PictureEquivalentsService.Item("Q2"),
              PictureEquivalentsService.Item("Q9")
            )
          )
        )
      )
    }

  test("a zero distance retains identity aliases and their items without nearby points"):
    fixture { service =>
      assertEquals(
        service.equivalents(Place.Id("zz_site"), PictureEquivalentsService.Kilometres(0.0)),
        Right(
          PictureEquivalentsService.Equivalents(
            Vector(Place.Id("wikidata_q9"), Place.Id("zz_site")),
            Vector(PictureEquivalentsService.Item("Q9"))
          )
        )
      )
    }

  test("an unknown place has no equivalents"):
    fixture { service =>
      assertEquals(
        service.equivalents(Place.Id("missing"), PictureEquivalentsService.Kilometres(3.0)),
        Right(PictureEquivalentsService.Equivalents(Vector.empty, Vector.empty))
      )
    }

object PictureEquivalentsContract:
  final case class Site(id: Place.Id, label: Place.Label, geometry: Place.Geometry)
  def sites: Vector[Site] = Vector(
    Site(
      Place.Id("zz_site"),
      Place.Label("The Göbekli Tepe"),
      Place.Geometry("""{"type":"Point","coordinates":[0,0]}""")
    ),
    Site(Place.Id("zz_A"), Place.Label("Gobekli Tepe"), Place.Geometry("""{"type":"Point","coordinates":[0.01,0]}""")),
    Site(Place.Id("zz_é"), Place.Label("Göbekli Tepe"), Place.Geometry("""{"type":"Point","coordinates":[0,0.01]}""")),
    Site(
      Place.Id("zz_😀"),
      Place.Label("Göbekli Tepe"),
      Place.Geometry("""{"type":"MultiPoint","coordinates":[[0,0.01],[0,0.02]]}""")
    ),
    Site(Place.Id("zz_far"), Place.Label("Göbekli Tepe"), Place.Geometry("""{"type":"Point","coordinates":[10,10]}""")),
    Site(Place.Id("zz_other"), Place.Label("Other"), Place.Geometry("""{"type":"Point","coordinates":[0,0]}""")),
    Site(
      Place.Id("zz_area"),
      Place.Label("Göbekli Tepe"),
      Place.Geometry("""{"type":"Polygon","coordinates":[[[0,0],[1,0],[1,1],[0,1],[0,0]]]}""")
    )
  )
