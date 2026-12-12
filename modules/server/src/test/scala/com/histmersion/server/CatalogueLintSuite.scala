package com.histmersion.server

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import com.histmersion.domain.catalogue.events.{EventsControllers, GeometryCodec}
import com.histmersion.domain.catalogue.places.{PlaceScopeService, PostgresPlaceScopeRepository}
import com.histmersion.domain.kernel.grant.Granted
import com.histmersion.domain.kernel.principal.Principal
import com.histmersion.kernel.boundary.text.Show.shown
import com.histmersion.util.database.{Instance, TestDatabase}
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec
import java.sql.DriverManager
import munit.FunSuite

final class CatalogueLintSuite extends FunSuite:
  import CatalogueLintSuite.*

  private def lintAnswer: Json =
    val step = CatalogueOracle.steps("data").head
    assertEquals(step.header, "lint")
    val lines = step.body.linesIterator.toVector
    val status = lines(1).takeWhile(_ != ' ')
    assertEquals(status, "200")
    val json = (lines(1).drop(status.length) +: lines.drop(2)).takeWhile(!_.startsWith("# ")).mkString("\n")
    readFromString(json.trim)(using JsonCodec.jsonValueCodec)

  private def recorded(rule: String): Json =
    lintAnswer.asObject
      .flatMap(_("rules"))
      .flatMap(_.asArray)
      .toVector
      .flatten
      .find(_.asObject.flatMap(_("rule")).flatMap(_.asString).contains(rule))
      .getOrElse(fail(s"data.txt's lint answer names no rule $rule"))

  private def canonical(json: Json): String =
    json.asObject match
      case Some(obj) =>
        obj.fields.sortBy(_._1).map((key, value) => s"""\"$key\":${canonical(value)}""").mkString("{", ",", "}")
      case None =>
        json.asArray match
          case Some(arr) => arr.map(canonical).mkString("[", ",", "]")
          case None      => writeToString(json)(using JsonCodec.jsonValueCodec)

  test(
    "the catalogue lint rules place-kind, place-grid-point and place-imported-point-area run over the fixture and answer data.txt's rows"
  ):
    TestDatabase.scratch("catalogue_lint") { settings =>
      TestDatabase.opened(settings, Instance.Holder("catalogue-lint")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val connection = DriverManager.getConnection(settings.url.shown, settings.login.shown, "")
        try
          val statement = connection.createStatement()
          try
            val _ = statement.execute(CatalogueOracle.resource("fixture.sql"))
          finally statement.close()
          placeRules.foreach { rule =>
            val statement = connection.createStatement()
            val rows =
              try
                val found = statement.executeQuery(rule.query)
                val ids = Vector.newBuilder[String]
                while found.next() do ids += found.getString(1)
                ids.result()
              finally statement.close()
            val answered = Json.fromJsonObject(
              hearth.kindlings.jsoniterjson.JsonObject(
                Vector(
                  "rule" -> Json.fromString(rule.name),
                  "description" -> Json.fromString(rule.description),
                  "count" -> Json.fromInt(rows.size),
                  "items" -> Json.fromValues(rows.map(Json.fromString))
                )
              )
            )
            assertEquals(rows.size, 0, s"${rule.name} lists ${rows.mkString(", ")} over the fixture")
            assertEquals(canonical(answered), canonical(recorded(rule.name)), rule.name)
          }
        finally connection.close()
      }
    }

  test("the event-correction-conflict rule reads the events service over the fixture and answers data.txt's row"):
    TestDatabase.scratch("catalogue_lint_conflicts") { settings =>
      TestDatabase.opened(settings, Instance.Holder("catalogue-lint-conflicts")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val connection = DriverManager.getConnection(settings.url.shown, settings.login.shown, "")
        try
          val statement = connection.createStatement()
          try
            val _ = statement.execute(CatalogueOracle.resource("fixture.sql"))
          finally statement.close()
        finally connection.close()
        val events = EventComponents.postgres(database.transactor, TestComposition.clock)(TestComposition.bundledEvents)
        val controllers = EventsControllers(
          events,
          PlaceScopeService(database.transactor, PostgresPlaceScopeRepository()),
          TestComposition.eventsLimits,
          GeometryCodec()
        )
        given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
        val items = controllers.conflicts().fold(problems => fail(problems.toString), identity)
        val answered = Json.fromJsonObject(
          hearth.kindlings.jsoniterjson.JsonObject(
            Vector(
              "rule" -> Json.fromString("event-correction-conflict"),
              "description" -> Json.fromString(conflictDescription),
              "count" -> Json.fromInt(items.size),
              "items" -> Json.fromValues(
                items.map(item =>
                  Json.fromJsonObject(
                    hearth.kindlings.jsoniterjson.JsonObject(
                      Vector(
                        "citekey" -> Json.fromString(item.target.shown),
                        "detail" -> Json.fromString(item.detail.shown)
                      )
                    )
                  )
                )
              )
            )
          )
        )
        assertEquals(canonical(answered), canonical(recorded("event-correction-conflict")))
      }
    }

object CatalogueLintSuite:
  def conflictDescription: String =
    "catalogue events a person corrected by hand whose catalogue has since changed the same field to something " +
      "else — the person's value is still applied; review each (`histmersion events corrections --status conflict`) " +
      "and either keep it (patch it again) or take the catalogue's (patch the field to the catalogue's value, which " +
      "retires the correction)"

  final case class Rule(name: String, description: String, query: String)

  def placeRules: Vector[Rule] = Vector(
    Rule(
      name = "place-kind",
      description =
        """point-only seed regions that are something else, by their Pleiades types and linked Wikidata item: a people or civic tribe (→ people), a province or diocese (→ polity, with a period), a settlement (→ site), a place Pleiades withdrew as a duplicate (→ merged into its replacement); one line each: id, label, current → proposed kind, why, evidence — `lint --rule place-kind --fix` applies them and re-matches findings to places""",
      query =
        """SELECT id FROM public.places WHERE dataset = 'seed' AND kind = 'region' AND ST_GeometryType(geom) = 'ST_Point' AND site_type IS NOT NULL ORDER BY id"""
    ),
    Rule(
      name = "place-grid-point",
      description =
        """Pleiades places whose point is only the centre of an atlas grid square, where a linked record (Wikidata's coordinate) gives a real point — `lint --rule place-grid-point --fix` moves them there and re-matches findings to places""",
      query =
        """SELECT id FROM public.places WHERE dataset = 'seed' AND ST_GeometryType(geom) = 'ST_Point' AND ST_X(geom) * 2 = round(ST_X(geom) * 2) AND ST_Y(geom) * 2 = round(ST_Y(geom) * 2) ORDER BY id"""
    ),
    Rule(
      name = "place-imported-point-area",
      description =
        """GeoNames and Wikidata places of an area kind (region, polity, people: `places.sources.point-area-kinds`) stored with only a point — no shape, so no region; the importer no longer keeps them. Listed: the counts by source, kind and dating, every one that holds a finding (and how many of those findings it is the only place of), then a sample — `lint --rule place-imported-point-area --fix` removes them with their names, links and finding matches, in batches, and matches the affected sources' findings again""",
      query =
        """SELECT id FROM public.places WHERE import_source <> '' AND kind = ANY(ARRAY['region','polity','people']) AND ST_GeometryType(geom) = 'ST_Point' ORDER BY id"""
    )
  )
