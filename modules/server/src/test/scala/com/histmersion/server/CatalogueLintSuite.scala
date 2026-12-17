package com.histmersion
package server

import domain.catalogue.checks.CatalogueChecks
import domain.catalogue.events.{EventsControllers, GeometryCodec}
import domain.catalogue.places.{
  PlaceCheckService,
  PlaceScopeService,
  PostgresPlaceCheckRepository,
  PostgresPlaceScopeRepository
}
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import kernel.boundary.text.Show.shown
import util.data.checks.{LintReport, Rule}
import util.database.{Instance, TestDatabase}

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.jsoniterjson.{Json, JsonObject}
import hearth.kindlings.jsoniterjson.codec.JsonCodec
import munit.FunSuite

import java.sql.DriverManager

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
    "the catalogue's checks report place-kind, place-grid-point and place-imported-point-area over the fixture as data.txt's rows"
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
        finally connection.close()
        val checks = CatalogueChecks(
          EventComponents.postgres(database.transactor, TestComposition.clock)(TestComposition.bundledEvents),
          PlaceCheckService(
            database.transactor,
            PostgresPlaceCheckRepository(),
            TestComposition.placeCheckSettings,
            TestComposition.clock
          )
        )
        given Granted.LibraryRead = Granted.LibraryRead(Principal.Local)
        given Granted.ResearchRead = Granted.ResearchRead(Principal.Local)
        given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
        given Granted.MediaRead = Granted.MediaRead(Principal.Local)
        val rules =
          Vector(Rule.Name("place-kind"), Rule.Name("place-grid-point"), Rule.Name("place-imported-point-area"))
        val reports = checks
          .report(rules, LintReport.Limit(50))
          .fold(problems => fail(problems.toString), identity)
        assertEquals(reports.map(_.rule), rules)
        reports.foreach { report =>
          val answered = Json.fromJsonObject(
            JsonObject(
              Vector(
                "rule" -> Json.fromString(report.rule.shown),
                "description" -> Json.fromString(report.description.shown),
                "count" -> Json.fromInt(report.count.shown.toInt),
                "items" -> Json.fromValues(
                  report.items.map(item =>
                    Json.fromJsonObject(
                      JsonObject(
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
          assertEquals(canonical(answered), canonical(recorded(report.rule.shown)), report.rule.shown)
        }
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
          JsonObject(
            Vector(
              "rule" -> Json.fromString("event-correction-conflict"),
              "description" -> Json.fromString(conflictDescription),
              "count" -> Json.fromInt(items.size),
              "items" -> Json.fromValues(
                items.map(item =>
                  Json.fromJsonObject(
                    JsonObject(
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
