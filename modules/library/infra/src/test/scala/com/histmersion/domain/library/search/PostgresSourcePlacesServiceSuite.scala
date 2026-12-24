package com.histmersion
package domain.library.search

import util.database.{Database, Instance, SourcePlacesLaw, TestDatabase}

import org.scalacheck.{Gen, Prop, Test}

final class PostgresSourcePlacesServiceSuite extends SourcePlacesServiceContract:
  private def application: Instance.Holder = Instance.Holder("source-places-suite")

  private def creator: String = """'{"kind": "unattributed", "surface": "rest"}'::jsonb"""

  private def seeded(placed: Vector[Search.Placed]): String =
    val sources = placed.map(_.finding.citekey).distinct.map(citekey => s"('$citekey', 'Title', $creator)")
    val findings = placed.map(one => s"('${one.finding.id}', '${one.finding.citekey}', 'A claim.', $creator)")
    val links = placed.flatMap(one => one.places.map(place => s"('${one.finding.id}', '$place')"))
    Vector(
      s"INSERT INTO sources (citekey, title, creator) VALUES ${sources.mkString(", ")}",
      s"INSERT INTO places (id, label, kind, creator) VALUES ('$land', 'Zqland', 'region', $creator), " +
        s"('$port', 'Zqport', 'site', $creator)",
      s"INSERT INTO findings (id, citekey, claim, creator) VALUES ${findings.mkString(", ")}",
      s"INSERT INTO finding_places (finding_id, place_id) VALUES ${links.mkString(", ")}"
    ).mkString("", ";\n", ";")

  private def opened[A](suite: String, placed: Vector[Search.Placed])(use: (Database, SourcePlacesService) => A): A =
    TestDatabase.scratch(suite) { settings =>
      TestDatabase.opened(settings, application) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        TestDatabase.scripted(suite = suite, script = seeded(placed))
        use(database, SourcePlacesService(database.transactor, PostgresSourcePlacesRepository()))
      }
    }

  protected def withService[A](placed: Vector[Search.Placed])(use: SourcePlacesService => A): A =
    opened("source_places", placed)((database, places) => SourcePlacesLaw.held(database)(use(places)))

  test("rows written around the triggers drift per source, and a rebuild brings both tables back"):
    opened("source_places_drift", placed) { (database, places) =>
      TestDatabase.scripted(
        suite = "source_places_drift",
        script = s"""SET session_replication_role = replica;
                     DELETE FROM source_places WHERE citekey = '$tell' AND place_id = '$port';
                     INSERT INTO source_places (citekey, place_id, label) VALUES ('$cove', '$land', 'Zqland');
                     UPDATE source_place_labels SET places = 5 WHERE citekey = '$cove' AND label = 'Zqport';"""
      )
      assertEquals(
        places.drift,
        Right(
          Vector(
            SourcePlaces.Drift(tell, SourcePlaces.Count(1), SourcePlaces.Count(0), SourcePlaces.Count(1)),
            SourcePlaces.Drift(cove, SourcePlaces.Count(0), SourcePlaces.Count(1), SourcePlaces.Count(3))
          )
        )
      )
      assert(SourcePlacesLaw.differences(database).nonEmpty)
      assertEquals(rebuilt(places), Right(SourcePlaces.Rebuilt(SourcePlaces.Count(3))))
      assertEquals(places.drift, Right(Vector.empty))
      assertEquals(SourcePlacesLaw.differences(database), Vector.empty)
    }

  private def citekeys: Vector[String] = Vector("zq_a", "zq_b", "zq_c", "zq_d")
  private def findingIds: Vector[String] = Vector("zq_f1", "zq_f2", "zq_f3", "zq_f4", "zq_f5")
  private def placeIds: Vector[String] = Vector("zq_p1", "zq_p2", "zq_p3", "zq_p4")
  private def labels: Vector[String] = Vector("Zqone", "Zqtwo", "zqone")

  private def sourceHeld(citekey: String): String = s"EXISTS (SELECT 1 FROM sources WHERE citekey = '$citekey')"

  private def findingHeld(id: String): String = s"EXISTS (SELECT 1 FROM findings WHERE id = '$id')"

  private def placeHeld(id: String): String = s"EXISTS (SELECT 1 FROM places WHERE id = '$id')"

  private def step: Gen[String] =
    val citekey = Gen.oneOf(citekeys)
    val id = Gen.oneOf(findingIds)
    val place = Gen.oneOf(placeIds)
    val label = Gen.oneOf(labels)
    Gen.frequency(
      2 -> citekey.map(c =>
        s"INSERT INTO sources (citekey, title, creator) VALUES ('$c', 'T', $creator) ON CONFLICT DO NOTHING"
      ),
      1 -> citekey.map(c => s"DELETE FROM sources WHERE citekey = '$c'"),
      1 -> Gen
        .zip(citekey, citekey)
        .map((c, d) => s"UPDATE sources SET citekey = '$d' WHERE citekey = '$c' AND NOT ${sourceHeld(d)}"),
      3 -> Gen
        .zip(id, citekey)
        .map((f, c) =>
          s"INSERT INTO findings (id, citekey, claim, creator) SELECT '$f', '$c', 'C', $creator " +
            s"WHERE ${sourceHeld(c)} ON CONFLICT DO NOTHING"
        ),
      1 -> id.map(f => s"DELETE FROM findings WHERE id = '$f'"),
      2 -> Gen
        .zip(id, citekey)
        .map((f, c) => s"UPDATE findings SET citekey = '$c' WHERE id = '$f' AND ${sourceHeld(c)}"),
      1 -> Gen.zip(id, id).map((f, g) => s"UPDATE findings SET id = '$g' WHERE id = '$f' AND NOT ${findingHeld(g)}"),
      1 -> Gen
        .zip(citekey, citekey)
        .map((c, d) =>
          s"UPDATE findings SET citekey = CASE WHEN citekey = '$c' THEN '$d' ELSE '$c' END " +
            s"WHERE citekey IN ('$c', '$d') AND ${sourceHeld(c)} AND ${sourceHeld(d)}"
        ),
      5 -> Gen
        .zip(id, place)
        .map((f, p) =>
          s"INSERT INTO finding_places (finding_id, place_id) SELECT '$f', '$p' " +
            s"WHERE ${findingHeld(f)} AND ${placeHeld(p)} ON CONFLICT DO NOTHING"
        ),
      2 -> Gen.zip(id, place).map((f, p) => s"DELETE FROM finding_places WHERE finding_id = '$f' AND place_id = '$p'"),
      1 -> place.map(p =>
        s"INSERT INTO finding_places (finding_id, place_id) SELECT f.id, '$p' FROM findings f " +
          s"WHERE ${placeHeld(p)} ON CONFLICT DO NOTHING"
      ),
      1 -> place.map(p => s"DELETE FROM finding_places WHERE place_id = '$p'"),
      2 -> Gen
        .zip(place, label)
        .map((p, l) =>
          s"INSERT INTO places (id, label, kind, creator) VALUES ('$p', '$l', 'region', $creator) ON CONFLICT DO NOTHING"
        ),
      1 -> place.map(p => s"DELETE FROM places WHERE id = '$p'"),
      2 -> Gen.zip(place, label).map((p, l) => s"UPDATE places SET label = '$l' WHERE id = '$p'"),
      1 -> label.map(l => s"UPDATE places SET label = '$l' WHERE id LIKE 'zq#_%' ESCAPE '#'"),
      1 -> Gen.zip(place, place).map((p, q) => s"UPDATE places SET id = '$q' WHERE id = '$p' AND NOT ${placeHeld(q)}"),
      1 -> Gen
        .zip(place, place)
        .map((p, q) =>
          s"UPDATE finding_places fp SET place_id = '$q' WHERE fp.place_id = '$p' AND ${placeHeld(q)} " +
            s"AND NOT EXISTS (SELECT 1 FROM finding_places o WHERE o.finding_id = fp.finding_id AND o.place_id = '$q'); " +
            s"DELETE FROM places WHERE id = '$p' AND '$p' <> '$q' AND ${placeHeld(q)}"
        ),
      1 -> Gen.const("TRUNCATE finding_places"),
      1 -> Gen.const("TRUNCATE findings CASCADE")
    )

  test("after every statement of any sequence of writes, both tables equal their specification"):
    val suite = "source_places_sequences"
    opened(suite, placed) { (database, _) =>
      val property = Prop.forAll(Gen.choose(1, 24).flatMap(size => Gen.listOfN(size, step))) { statements =>
        TestDatabase.scripted(
          suite = suite,
          script = "TRUNCATE finding_places; DELETE FROM findings WHERE id LIKE 'zq#_%' ESCAPE '#'; " +
            "DELETE FROM sources WHERE citekey LIKE 'zq#_%' ESCAPE '#'; DELETE FROM places WHERE id LIKE 'zq#_%' ESCAPE '#'"
        )
        val drifted = statements.zipWithIndex.iterator
          .flatMap { (statement, index) =>
            TestDatabase.scripted(suite = suite, script = statement)
            val found = SourcePlacesLaw.differences(database)
            Option.when(found.nonEmpty)(
              s"after ${statements.take(index + 1).mkString("\n  ", ";\n  ", "")}\n${found.mkString("\n")}"
            )
          }
          .nextOption()
        drifted.fold(Prop.passed)(failure => Prop.falsified :| failure)
      }
      val checked = Test.check(Test.Parameters.default.withMinSuccessfulTests(60).withWorkers(1), property)
      assert(checked.passed, checked.status.toString)
    }
