package com.histmersion
package server

import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.rights.{Attribution, Licence}
import domain.kernel.time.Year
import domain.library.sources.{PostgresSourceFacts, PostgresSourceRepository}
import domain.media.assets.{Asset, AssetService, AssetStore, Bytes, Mime, Name, NewFigure, Rights}
import kernel.boundary.db.Binary
import kernel.boundary.db.PeriodDb
import kernel.boundary.db.BinaryDb.given
import kernel.boundary.db.NewtypeDb.given
import util.database.{Instance, TestDatabase}
import util.database.Sql.written
import util.database.stored.StoredCreator
import util.identity.{Ids, Origin}

import com.augustnagro.magnum.sql
import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}
import java.util.Random

final class AssetStoredRowSuite extends FunSuite:
  private def clock: Clock = Clock.fixed(Instant.parse("2026-12-13T10:00:00Z"), ZoneOffset.UTC)
  private def time: Asset.Time = Asset.Time.of(clock)

  private def figure: NewFigure = NewFigure(
    Name("synthetic.png"),
    Mime("image/png"),
    Bytes.from((-128 to 127).map(_.toByte).toVector),
    Some(NewFigure.Width(40)),
    Some(NewFigure.Height(30))
  )

  private def asset: Asset = Asset(
    uid = Id.v7[Asset](clock.instant(), Id.Random(high = 1L, low = 2L)),
    revision = Asset.revision(time),
    origin = Asset.Origin.Provider(
      Asset.Provider("zq-provider"),
      Asset.Key("zq-picture"),
      page = Some(Asset.Url("https://example.test/picture")),
      original = Some(Asset.Url("https://example.test/original"))
    ),
    figure = figure,
    kind = Some(Asset.Kind.Plan),
    caption = Some(Asset.Caption("Synthetic plan")),
    rights = Rights(
      Some(Licence.Statement("CC0-1.0")),
      Some(Licence.Url("https://creativecommons.org/publicdomain/zero/1.0/")),
      Some(Attribution.Author("Synthetic collection")),
      Some(Attribution.Credit("Synthetic credit"))
    ),
    period = Asset.Period.from(start = Some(Year(-1600L)), end = Some(Year(-1200L))).getOrElse(fail("period")),
    geometry = Some(Asset.Geometry("POINT(34.5 40)")),
    thumbnail = Some(
      NewFigure(
        Name("synthetic.png"),
        Mime("image/jpeg"),
        Bytes.from(Vector(4.toByte)),
        Some(NewFigure.Width(4)),
        Some(NewFigure.Height(3))
      )
    ),
    retrieved = Some(Asset.Retrieved.lift.carried(time)),
    provenance = Asset.Provenance(
      Creator.Manual(Creator.Part.Known(Creator.Surface.Rest)),
      Some(time),
      time,
      Id.v7[Origin](clock.instant(), Id.Random(high = 3L, low = 4L))
    )
  )

  test("every populated provider column round trips through explicit nested tuple assembly"):
    TestDatabase.scratch("media_asset_row") { settings =>
      TestDatabase.opened(settings, Instance.Holder("asset-row-suite")) { database =>
        val _ = database.migrate().getOrElse(fail("migration"))
        val expected = asset
        val service = AssetStore(
          database.transactor,
          PostgresSourceFacts(PostgresSourceRepository()),
          AssetService.Site(clock, Ids(clock, Random(77)), expected.provenance.origin)
        )
        val owner = Asset.Provider("zq-provider")
        val key = Asset.Key("zq-picture")
        val page = Asset.Url("https://example.test/picture")
        val original = Asset.Url("https://example.test/original")
        val period = PeriodDb.text(start = expected.period.start, end = expected.period.end)
        val written = database.transactor.write(Right(sql"""INSERT INTO assets
          (uid, provider, provider_key, source_url, original_url, name, mime, bytes, sha256,
           width, height, kind, caption, license, license_url, author, credit, period, geom,
           thumb, thumb_mime, thumb_width, thumb_height, retrieved_at, creator, created_at, updated_at, origin)
          VALUES (${expected.uid}, $owner, $key, $page, $original, ${expected.figure.name}, ${expected.figure.mime},
            ${Binary.lift.carried(expected.figure.bytes)}, ${expected.figure.sha256}, ${expected.figure.width},
            ${expected.figure.height}, 'plan', ${expected.caption}, ${expected.rights.statement}, ${expected.rights.url},
            ${expected.rights.author}, ${expected.rights.credit}, $period::int8range,
            ST_GeomFromText(${expected.geometry}, 4326),
            ${expected.thumbnail.map(f => Binary.lift.carried(f.bytes))}, ${expected.thumbnail.map(_.mime)},
            ${expected.thumbnail.flatMap(_.width)}, ${expected.thumbnail.flatMap(_.height)}, ${expected.retrieved},
            ${StoredCreator.written(expected.provenance.creator)}::jsonb, ${expected.provenance.created},
            ${expected.provenance.updated}, ${expected.provenance.origin})""".update.written))
        assertEquals(written, Right(1))
        val saved = service.show(expected.uid).fold(p => fail(p.toString), identity)
        assertEquals(saved, expected)
        val _ = database.transactor.write(
          Right(sql"UPDATE assets SET sha256 = 'wrong' WHERE uid = ${saved.uid}".update.written)
        )
        assert(service.show(saved.uid).isLeft)
      }
    }
