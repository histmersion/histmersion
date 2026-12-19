package com.histmersion
package domain.catalogue.gazetteer

import util.database.{Instance, TestDatabase}
import util.database.Sql.rows

import com.augustnagro.magnum.sql
import munit.FunSuite

final class PlaceKeyParitySuite extends FunSuite:
  private def names: Vector[String] = Vector(
    "Hattusas",
    "The  KulTEPE",
    "Bogazkoy (Hattusa)",
    "Çatalhöyük",
    "Rus'",
    "Месопотамия",
    "Гърция",
    "ΜΥΚΗΝΑΙ",
    "Æthelney — Œland"
  )

  test("a geocode key equals the database's histmersion_place_key for Latin, Cyrillic and Greek capitals"):
    TestDatabase.scratch("catalogue_place_key") { settings =>
      TestDatabase.opened(settings, Instance.Holder("place-key-parity")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        names.foreach { name =>
          val stored = database.transactor.read(sql"SELECT histmersion_place_key($name)".query[String].rows)
          assertEquals(stored, Right(Vector(Geocode.Key.rawOf(Geocode.key(name)))), name)
        }
      }
    }
