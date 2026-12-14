package com.histmersion
package domain.catalogue.places

import domain.catalogue.places.stored.SiteTypeDecoder
import kernel.boundary.db.NewtypeDb.given
import util.database.{Instance, TestDatabase}
import util.database.Sql.rows

import com.augustnagro.magnum.sql
import munit.FunSuite

final class SiteTypesSqlSuite extends FunSuite:
  test("missing, null and unrelated properties do not invoke Wikidata classification and retain twin answers"):
    val documents = Vector(
      "{}",
      "null",
      """{"p31":null}""",
      """{"p31":"Q515"}""",
      """{"p31":[]}""",
      """{"p31":["Q515"]}""",
      """{"p31":["Q515","Q16560","Q44539"]}""",
      """{"class":"Q515"}""",
      """{"feature_types":"settlement"}""",
      """{"feature_types":"settlement,temple,palace"}""",
      """{"fcode":"P.PPL"}""",
      """{"fcode":"P.PPL","p31":["Q515"]}"""
    )
    TestDatabase.scratch("site_type_projection") { settings =>
      TestDatabase.opened(settings, Instance.Holder("site-type-projection")) { database =>
        documents.foreach { document =>
          val properties = Place.Properties.lifted(document)
          val kind = Place.Kind("site")
          val answer = database.transactor
            .read {
              sql"SELECT ${SiteTypesSql.expr(sql"p")} FROM (SELECT $kind::text AS kind, NULL::text AS site_type, $properties::jsonb AS properties) p"
                .query[Option[Place.Entry.SiteType]]
                .rows
            }
            .toOption
            .get
            .head
          val place = Place(Place.Id("zz_projection"), Place.Label("Projection"), kind, properties = Some(properties))
          assertEquals(
            answer,
            SiteTypeDecoder().of(place).map(kind => Place.Entry.SiteType.lift.carried(kind.wire)),
            document
          )
        }
      }
    }
