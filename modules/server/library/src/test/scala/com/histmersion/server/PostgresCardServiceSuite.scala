package com.histmersion
package server

import config.catalogue.EventsConfig
import domain.catalogue.maptiles.{MapTileService, MvtWriter}
import domain.catalogue.places.{PictureEquivalentsService, PostgresPictureEquivalents}
import domain.library.sources.{PostgresSourceFacts, PostgresSourceRepository}
import domain.media.assets.{
  AssetRepo,
  AssetService,
  CardRepo,
  CardService,
  DisplayedRepo,
  DisplayService,
  MapRepo,
  MediaMapLayer,
  PictureMapProjection,
  PictureService,
  TargetFacts
}
import kernel.boundary.db.NewtypeDb.given
import util.database.{Instance, TestDatabase}
import util.database.Sql.written
import util.identity.{Ids, OriginService, PostgresOriginRepository}
import util.runtime.Live

import com.augustnagro.magnum.sql
import org.ekrich.config.ConfigFactory

import java.util.Random

final class PostgresCardServiceSuite extends CardServiceContract:
  protected def fixture[A](use: CardServiceContract.World => A): A =
    TestDatabase.scratch("card_service", collation = TestDatabase.Collation.Linguistic) { settings =>
      TestDatabase.opened(settings, Instance.Holder("card-service-suite")) { database =>
        val _ = database.migrate().getOrElse(fail("no schema"))
        val seeded = database.transactor.write {
          CardServiceContract.catalogue.places.values.toVector.foreach { place =>
            val _ = sql"""INSERT INTO places (id, label, kind, geom, creator) VALUES
              (${place.id}, ${place.label}, ${place.kind}, ST_GeomFromGeoJSON(${place.geometry}),
              '{"kind":"unattributed","surface":"rest"}')""".update.written
          }
          val _ = sql"""INSERT INTO place_aliases (alias, place_id) VALUES ('zz_former', 'zz_card')""".update.written
          val _ = sql"""INSERT INTO place_links (place_id, scheme, external_id, relation)
            VALUES ('zz_card', 'wikidata', 'Q1', 'exact_match')""".update.written
          Right(())
        }
        assertEquals(seeded, Right(()))
        val origin =
          OriginService(database.transactor, PostgresOriginRepository()).here().getOrElse(fail("no origin")).id
        val site = AssetService.Site(TestLibraryDefaults.clock, Ids(TestLibraryDefaults.clock, Random(19)), origin)
        val facts = PostgresSourceFacts(PostgresSourceRepository())
        val targets = TargetFacts.Known[Unit](CardServiceContract.locations)
        val events = EventsConfig
          .settings(ConfigFactory.parseString(TestLibraryDefaults.bundled).resolve())
          .getOrElse(fail("no event settings"))
        use(
          CardServiceContract.World(
            CardService(
              database.transactor,
              CardRepo(),
              PictureEquivalentsService(database.transactor, PostgresPictureEquivalents())
            ),
            LibraryStores.stored(database, origin = origin),
            AssetService(database.transactor, AssetRepo(), facts, site),
            PictureService(database.transactor, AssetRepo(), facts, targets, site),
            DisplayService(database.transactor, AssetRepo(), DisplayedRepo(), facts, targets, site),
            database.transactor,
            MediaMapLayer(database.transactor, MapRepo(), PictureMapProjection()),
            MapTileService(
              database.transactor,
              MapTilesComponents.repository(database.transactor, events),
              MvtWriter(),
              Live.fixed(TestLibraryDefaults.tileSettings)
            )
          )
        )
      }
    }
