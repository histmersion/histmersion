package com.histmersion
package server

import domain.catalogue.places.PictureSiteService
import domain.catalogue.places.{Place, PostgresPictureSites}
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.time.Year
import domain.library.sources.{PostgresSourceFacts, PostgresSourceRepository}
import domain.media.assets.AssetRepo
import domain.media.assets.PictureService
import domain.media.assets.{Asset, AssetService, CatalogueTargetFacts, PictureTarget}
import kernel.boundary.db.NewtypeDb.given
import util.database.{Instance, TestDatabase}
import util.database.Sql.{rows, written}
import util.database.stored.StoredCreator
import util.identity.Ids

import com.augustnagro.magnum.sql
import munit.FunSuite

import java.util.Random

final class CatalogueTargetFactsSuite extends FunSuite:
  test("pictures inherit clipped place points and event dates/points through catalogue-owned queries"):
    TestDatabase.scratch("media_target_facts") { settings =>
      TestDatabase.opened(settings, Instance.Holder("media-target-facts")) { database =>
        val _ = database.migrate().getOrElse(fail("migration"))
        val creator = StoredCreator.written(Creator.Unknown(None))
        val kind = Place.Kind("polity")
        val seeded = database.transactor.write(
          Right(
            sql"""INSERT INTO land (geom) VALUES (ST_GeomFromText('POLYGON((0 0,0 2,2 2,2 0,0 0))',4326))""".update.written +
              sql"""INSERT INTO places (id, label, kind, geom, period, creator)
                VALUES ('zq_place', 'Synthetic place', $kind,
                  ST_GeomFromText('POLYGON((0 0,0 4,4 4,4 0,0 0))',4326),
                  '[-1600,-1199)'::int8range, $creator::jsonb)""".update.written +
              sql"""INSERT INTO places (id, label, kind, geom, creator)
                VALUES ('zq_open', 'Undated place', $kind, ST_GeomFromText('POINT(5 5)',4326), $creator::jsonb)""".update.written +
              sql"""INSERT INTO events (id, label, place_id, not_before, not_after, creator)
                VALUES ('zq_event', 'Synthetic event', 'zq_place', -1400, -1300, $creator::jsonb)""".update.written
          )
        )
        assertEquals(seeded, Right(4))
        val facts = CatalogueTargetFacts(PictureSiteService(database.transactor, PostgresPictureSites()))
        val place =
          database.transactor.read(facts.current(AssetServiceContract.place)).fold(p => fail(p.toString), identity)
        assertEquals(place.geometry, Some(AssetServiceContract.geometry(lat = Place.Lat(1.0), lon = Place.Lon(1.0))))
        assertEquals(place.period.start, Some(Year(-1600L)))
        assertEquals(place.period.end, Some(Year(-1200L)))
        val event =
          database.transactor.read(facts.current(AssetServiceContract.event)).fold(p => fail(p.toString), identity)
        assertEquals(event.geometry, Some(AssetServiceContract.geometry(lat = Place.Lat(2.0), lon = Place.Lon(2.0))))
        assertEquals(event.period.start, Some(Year(-1400L)))
        assertEquals(event.period.end, Some(Year(-1300L)))
        val _ = database.transactor.write(
          Right(sql"UPDATE events SET geom = ST_GeomFromText('POINT(3 3)',4326) WHERE id = 'zq_event'".update.written)
        )
        assertEquals(
          database.transactor.read(facts.current(AssetServiceContract.event)).map(_.geometry),
          Right(Some(AssetServiceContract.geometry(lat = Place.Lat(3.0), lon = Place.Lon(3.0))))
        )
        val open = PictureTarget.Place(PictureTarget.Id("zq_open"))
        assertEquals(database.transactor.read(facts.current(open)).map(_.period), Right(Asset.Period.open))
        val pictures = PictureService(
          transactor = database.transactor,
          sources = PostgresSourceFacts(PostgresSourceRepository()),
          targets = facts,
          site = AssetService
            .Site(TestLibraryDefaults.clock, Ids(TestLibraryDefaults.clock, Random(83)), TestLibraryDefaults.origin),
          assets = AssetRepo()
        )
        given Granted.MediaWrite = Granted.MediaWrite(Principal.Local)
        val saved = pictures
          .save(
            AssetServiceContract.provider(Asset.Provider("zq-provider"), Asset.Key("undated"), 1),
            open,
            None,
            AssetServiceContract.creator
          )
          .fold(p => fail(p.toString), _.asset)
        assertEquals(saved.geometry, Some(AssetServiceContract.geometry(lat = Place.Lat(5.0), lon = Place.Lon(5.0))))
        assertEquals(
          database.transactor.read(
            sql"SELECT period IS NULL FROM assets WHERE uid = ${saved.uid} ORDER BY uid".query[Boolean].rows
          ),
          Right(Vector(true))
        )
        assert(database.transactor.read(facts.current(PictureTarget.Event(PictureTarget.Id("zq_missing")))).isLeft)
        val staged = database.transactor.atomically {
          for
            _ <- database.transactor.write(
              Right(
                sql"UPDATE places SET geom = ST_GeomFromText('POINT(7 7)',4326) WHERE id = 'zq_open'".update.written
              )
            )
            found <- database.transactor.read(facts.current(open))
          yield found
        }
        assertEquals(
          staged.map(_.geometry),
          Right(Some(AssetServiceContract.geometry(lat = Place.Lat(7.0), lon = Place.Lon(7.0))))
        )
        val _ = database.transactor.write(
          Right(sql"UPDATE places SET period = 'empty'::int8range WHERE id = 'zq_place'".update.written)
        )
        assert(database.transactor.read(facts.current(AssetServiceContract.place)).isLeft)
      }
    }
