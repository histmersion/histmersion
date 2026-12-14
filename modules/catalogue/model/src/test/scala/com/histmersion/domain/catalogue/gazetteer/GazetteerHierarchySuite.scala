package com.histmersion
package domain.catalogue.gazetteer

import domain.catalogue.places.{CatalogueState, Place}

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

final class GazetteerHierarchySuite extends FunSuite:
  test("hierarchy refuses malformed stored coordinates"):
    val place = Place(
      Place.Id("broken"),
      Place.Label("Broken"),
      importSource = Some(Place.ImportSource("lpf:local")),
      geometry = Some(
        Place.Geometry(
          """{"type":"Point","coordinates":[2,"bad"]}"""
        )
      )
    )
    assert(GazetteerImport.inMemoryHierarchy(CatalogueState(places = Map(place.id -> place))).isLeft)

  test("hierarchy writes strict polygon containment, excludes holes and is idempotent"):
    val region = Place(
      Place.Id("region"),
      Place.Label("Region"),
      geometry = Some(
        Place.Geometry(
          """{"type":"Polygon","coordinates":[[[0,0],[10,0],[10,10],[0,10],[0,0]],[[4,4],[6,4],[6,6],[4,6],[4,4]]]}"""
        )
      )
    )
    val inside = Place(
      Place.Id("inside"),
      Place.Label("Inside"),
      geometry = Some(
        Place.Geometry(
          """{"type":"Point","coordinates":[2,3]}"""
        )
      )
    )
    val hole = Place(
      Place.Id("hole"),
      Place.Label("Hole"),
      geometry = Some(
        Place.Geometry(
          """{"type":"Point","coordinates":[5,5]}"""
        )
      )
    )
    val edge = Place(
      Place.Id("edge"),
      Place.Label("Edge"),
      geometry = Some(
        Place.Geometry(
          """{"type":"Point","coordinates":[10,3]}"""
        )
      )
    )
    val imported =
      inside.modify(_.id).setTo(Place.Id("imported")).modify(_.importSource).setTo(Some(Place.ImportSource("geonames")))
    val original =
      CatalogueState(places = Vector(region, inside, hole, edge, imported).map(value => value.id -> value).toMap)
    val (after, result) =
      GazetteerImport.inMemoryHierarchy(original).fold(problems => fail(problems.toString), identity)
    assertEquals(result.edgesCreated, Gazetteer.Count(1L))
    assertEquals(after.relations.map(_.childId), Vector(inside.id))
    val (again, repeated) = GazetteerImport.inMemoryHierarchy(after).fold(problems => fail(problems.toString), identity)
    assertEquals(again, after)
    assertEquals(repeated.edgesCreated, Gazetteer.Count(0L))
