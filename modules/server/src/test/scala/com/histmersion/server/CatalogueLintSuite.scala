package com.histmersion.server

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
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

object CatalogueLintSuite:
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
