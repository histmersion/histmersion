package com.histmersion
package domain.catalogue.events

import domain.catalogue.places.Place
import util.database.{Instance, TestDatabase}
import util.database.Sql.rows

import com.augustnagro.magnum.sql
import munit.FunSuite

import scala.util.Random

final class PostgresGeometrySuite extends FunSuite:
  test("regional outline simplification agrees with PostGIS and retains topology"):
    val areas =
      documents.filter(document => document.contains("Polygon") && !document.contains("GeometryCollection")) ++ Vector(
        """{"type":"Polygon","coordinates":[[[0,0,9],[5,0.01,8],[10,0,7],[10,10,6],[0,10,5],[0,0,9]]]}""",
        """{"type":"Polygon","coordinates":[[[0,0],[1,0],[2,0],[3,0],[3,1],[3,2],[3,3],[2,3],[1,3],[0,3],[0,2],[0,1],[0,0]]]}""",
        """{"type":"MultiPolygon","coordinates":[[[[90,110],[80,180],[50,160],[10,170],[10,140],[20,110],[90,110]]],[[[40,80],[100,100],[120,160],[170,180],[190,70],[140,10],[110,40],[60,40],[40,80]],[[180,70],[170,110],[142.5,128.5],[128.5,77.5],[90,60],[180,70]]]]}"""
      )
    TestDatabase.scratch("catalogue_outlines") { settings =>
      TestDatabase.opened(settings, Instance.Holder("outline-oracle")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        areas.foreach { document =>
          Vector(0.0, 0.02, 0.5, 5.0, 40.0, 100.0).foreach { tolerance =>
            val expected = database.transactor
              .read(
                sql"SELECT ST_AsGeoJSON(ST_SimplifyPreserveTopology(ST_GeomFromGeoJSON($document), $tolerance), 4)"
                  .query[String]
                  .rows
              )
              .getOrElse(fail("PostGIS outline"))
              .headOption
              .getOrElse(fail("outline row"))
            val actual = GeometryCodec()
              .outline(Event.Geometry.lifted(document), EventService.GeoTolerance.lifted(tolerance))
              .map(Event.Geo.Outline.rawOf)
            assertEquals(actual, Right(expected), s"$document at $tolerance")
          }
        }
      }
    }

  test("ellipsoid distances agree with PostGIS including poles, datelines and antipodes"):
    val random = new Random(4719L)
    def point(lon: Double, lat: Double): Place.Point =
      Place.Point(lat = Place.Lat.lifted(lat), lon = Place.Lon.lifted(lon))
    val examples = Vector(
      (point(lon = 0.0, lat = 0.0), point(lon = 0.0, lat = 0.0)),
      (point(lon = 0.0, lat = 0.0), point(lon = 180.0, lat = 0.0)),
      (point(lon = 0.0, lat = 45.0), point(lon = 180.0, lat = -45.0)),
      (point(lon = 10.0, lat = 90.0), point(lon = -170.0, lat = -90.0)),
      (point(lon = 179.9, lat = 40.0), point(lon = -179.9, lat = 40.0)),
      (point(lon = -5.71475, lat = 50.06632), point(lon = -3.07009, lat = 58.64402))
    ) ++ Vector.fill(200) {
      (
        point(lon = random.nextDouble() * 360.0 - 180.0, lat = random.nextDouble() * 180.0 - 90.0),
        point(lon = random.nextDouble() * 360.0 - 180.0, lat = random.nextDouble() * 180.0 - 90.0)
      )
    } ++ Vector.fill(40) {
      val lat = random.nextDouble() * 160.0 - 80.0
      (
        point(lon = 0.0, lat = lat),
        point(lon = 179.5 + random.nextDouble() * 0.5, lat = -lat + random.nextDouble() * 0.1)
      )
    }
    TestDatabase.scratch("catalogue_geodesy") { settings =>
      TestDatabase.opened(settings, Instance.Holder("geodesy-oracle")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        examples.foreach { (from, to) =>
          val x1 = Place.Lon.rawOf(from.lon)
          val y1 = Place.Lat.rawOf(from.lat)
          val x2 = Place.Lon.rawOf(to.lon)
          val y2 = Place.Lat.rawOf(to.lat)
          val expected = database.transactor
            .read(
              sql"SELECT ST_Distance(ST_SetSRID(ST_Point($x1, $y1), 4326)::geography, ST_SetSRID(ST_Point($x2, $y2), 4326)::geography) / 1000.0"
                .query[Double]
                .rows
            )
            .getOrElse(fail("PostGIS distance"))
            .headOption
            .getOrElse(fail("distance row"))
          assertEqualsDouble(
            Event.FindingRef.Km.rawOf(Geodesy.distance(from = from, to = to)),
            expected,
            1e-6,
            s"($x1,$y1) to ($x2,$y2)"
          )
        }
      }
    }

  private def documents: Vector[String] = Vector(
    """{"type":"Point","coordinates":[25.4,36.4,100]}""",
    """{"type":"MultiPoint","coordinates":[[0,0],[1,1],[9,9]]}""",
    """{"type":"LineString","coordinates":[[0,5],[0,0],[0,10]]}""",
    """{"type":"LineString","coordinates":[[0,5],[0,10]]}""",
    """{"type":"MultiLineString","coordinates":[[[0,0],[2,0],[10,0]],[[20,0],[30,0]]]}""",
    """{"type":"Polygon","coordinates":[[[0,0],[10,0],[10,10],[0,10],[0,0]],[[2,3],[8,3],[8,7],[2,7],[2,3]]]}""",
    """{"type":"Polygon","coordinates":[[[130,120],[120,190],[30,140],[50,20],[190,20],[170,100],[90,60],[90,130],[130,120]]]}""",
    """{"type":"MultiPolygon","coordinates":[[[[0,0],[10,0],[10,1],[0,1],[0,0]]],[[[20,20],[22,20],[22,24],[20,24],[20,20]]]]}""",
    """{"type":"GeometryCollection","geometries":[{"type":"Point","coordinates":[100,80]},{"type":"Polygon","coordinates":[[[0,0],[10,0],[10,10],[0,10],[0,0]]]}]}""",
    """{"type":"GeometryCollection","geometries":[]}"""
  )

  private def windows: Vector[Event.Query.Area] = Vector(
    Event.Query
      .Area(minLon = Place.Lon(0.0), minLat = Place.Lat(0.0), maxLon = Place.Lon(1.0), maxLat = Place.Lat(1.0)),
    Event.Query
      .Area(minLon = Place.Lon(30.0), minLat = Place.Lat(30.0), maxLon = Place.Lon(40.0), maxLat = Place.Lat(40.0)),
    Event.Query
      .Area(minLon = Place.Lon(9.0), minLat = Place.Lat(9.0), maxLon = Place.Lon(10.0), maxLat = Place.Lat(10.0)),
    Event.Query
      .Area(minLon = Place.Lon(99.0), minLat = Place.Lat(79.0), maxLon = Place.Lon(101.0), maxLat = Place.Lat(81.0))
  )

  test("typed geometry anchors and envelopes agree with PostGIS across GeoJSON variants"):
    TestDatabase.scratch("catalogue_geometry") { settings =>
      TestDatabase.opened(settings, Instance.Holder("geometry-oracle")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        documents.foreach { document =>
          val shape = GeometryCodec().parse(Event.Geometry.lifted(document)).getOrElse(fail(document))
          windows.foreach { area =>
            val minLon = Place.Lon.rawOf(area.minLon)
            val minLat = Place.Lat.rawOf(area.minLat)
            val maxLon = Place.Lon.rawOf(area.maxLon)
            val maxLat = Place.Lat.rawOf(area.maxLat)
            val compared = database.transactor
              .read(
                sql"""SELECT CASE WHEN ST_IsEmpty(p) THEN NULL ELSE ST_X(p) END,
                            CASE WHEN ST_IsEmpty(p) THEN NULL ELSE ST_Y(p) END,
                            g && ST_MakeEnvelope($minLon, $minLat, $maxLon, $maxLat, 4326)
                     FROM (SELECT ST_GeomFromGeoJSON($document) AS g) geometry
                     CROSS JOIN LATERAL (SELECT ST_PointOnSurface(g) AS p) anchor"""
                  .query[(Option[Double], Option[Double], Boolean)]
                  .rows
              )
              .getOrElse(fail("PostGIS projection"))
              .headOption
              .getOrElse(fail("projection row"))
            val expected = for x <- compared._1; y <- compared._2 yield (x, y)
            assertEquals(
              shape.anchor.map(point => (Place.Lon.rawOf(point.lon), Place.Lat.rawOf(point.lat))),
              expected,
              document
            )
            assertEquals(shape.overlaps(area), compared._3, document)
          }
        }
      }
    }
