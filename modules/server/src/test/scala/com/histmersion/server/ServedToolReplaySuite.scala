package com.histmersion
package server

import kernel.boundary.text.Show.shown
import util.database.{DatabaseSettings, TestDatabase}
import util.storage.{Files, Location}

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import hearth.kindlings.jsoniterjson.{Json, JsonObject}
import hearth.kindlings.jsoniterjson.codec.JsonCodec
import munit.FunSuite
import sttp.model.Method

import java.nio.charset.StandardCharsets.UTF_8
import java.sql.DriverManager
import java.time.{Clock, Instant, ZoneOffset}

import scala.concurrent.duration.Duration

final class ServedToolReplaySuite extends FunSuite:
  override val munitTimeout: Duration = Duration(10, "min")

  private def accepted[A](result: Either[?, A]): A = result.fold(problems => fail(problems.toString), identity)

  private def production(
      suite: String
  )(conversation: (DatabaseSettings, DataWorkHarness.Call => DataWorkHarness.Exchange) -> Unit): Unit =
    TestDatabase.scratch(suite) { database =>
      val exit = accepted(Files.temporary(Location.Scratch) {
        val installed = DataWorkHarness.installed(
          summon[Files],
          database,
          Vector.empty,
          Clock.fixed(Instant.parse("2026-12-18T12:00:00Z"), ZoneOffset.UTC)
        )
        DataWorkHarness.production(installed.context, send => conversation(database, send))
      })
      assertEquals(exit, ServerExit.Stopped)
    }

  private def matched(answer: String, line: Int, heading: String, body: String): Vector[DataOracle.Step] =
    val lines = heading +: body.split("\n", -1).toVector
    val steps = DataOracle.steps.filter(_.answer == answer)
    val inside = steps.filter(step => step.line >= line && step.line < line + lines.size)
    assert(inside.headOption.exists(_.line == line), s"$answer:$line has no step of its own")
    inside.map { step =>
      val end = steps.find(_.line > step.line).fold(line + lines.size)(_.line)
      assert(end <= line + lines.size, s"${step.id} runs past the answer's block")
      val text = lines.slice(step.line - line, end - line).mkString("", "\n", "\n")
      assertEquals(DataOracle.digest(text), step.sha256, s"${step.id}\n$text")
      step
    }

  test("research/articles.txt: master's MCP answers through the production server"):
    assert(ResearchOracle.available("captures.jsonl"), "the pinned-master research checkpoints are missing")
    val captures = ResearchOracle.captures
    val selected = ResearchOracle.tables(captures)
    val answers = OracleAnswer(OracleAnswer.names(ResearchOracle.resource("names-articles.tsv")))
    val entries = ResearchOracle.ledger.filter(entry =>
      entry.block.file == "articles" && entry.path == "/mcp" && entry.status == "same"
    )
    assertEquals(entries.size, 20)
    val steps = Vector.newBuilder[DataOracle.Step]
    production("m8_served_articles_tools") { (database, send) =>
      val connection = DriverManager.getConnection(database.url.shown, database.login.shown, "")
      try
        entries.foreach { entry =>
          val capture =
            ResearchOracle.captured(entry, captures).getOrElse(fail(s"missing checkpoint ${entry.block.heading}"))
          ResearchOracle.restore(connection, capture, selected)
          val answered = send(DataWorkHarness.Call.tool(ResearchOracle.asked(capture)))
          val actual = answers
            .of(answered.status, ResearchOracle.toolText(answered.text))
            .stripPrefix(s"${answered.status.toString} ")
          assertNoDiff(actual, entry.block.body, entry.block.heading)
          steps ++= matched(
            answer = "research/articles.txt",
            line = entry.block.line,
            heading = entry.block.heading,
            body = actual
          )
        }
      finally connection.close()
    }
    assertEquals(steps.result().map(_.id), ServedToolReplaySuite.articleSteps)

  private def object_(value: Json): JsonObject =
    value.asObject.getOrElse(fail(s"not an object: ${writeToString(value)(using JsonCodec.jsonValueCodec)}"))

  private def revision(send: DataWorkHarness.Call => DataWorkHarness.Exchange, path: Vector[(String, Json)]): Json =
    val segments = Vector("citekey", "name").map(key =>
      path.collectFirst { case (`key`, value) => value.asString }.flatten.getOrElse(fail(s"no $key"))
    )
    val detail = send(
      DataWorkHarness.Call.plain(Method.GET, s"/api/sources/${segments(0)}/assets/${segments(1)}/detail")
    )
    if detail.status == 200 then DataOracle.field(DataOracle.json(detail.text), "revision") else Json.fromInt(0)

  private def adapted(send: DataWorkHarness.Call => DataWorkHarness.Exchange, request: String): String =
    val call = object_(DataOracle.json(request))
    val parameters = object_(DataOracle.field(Json.Obj(call), "params"))
    val arguments = object_(DataOracle.field(Json.Obj(parameters), "arguments")).fields.toVector
    val (name, argued) = DataOracle.text(Json.Obj(parameters), "name") match
      case "patch_asset" =>
        val (path, patch) = arguments.partition((key, _) => key == "citekey" || key == "name")
        "patch_asset" -> (path :+ ("body" -> Json.Obj(JsonObject(patch :+ ("revision" -> revision(send, path))))))
      case "asset_links" if arguments.exists(_._1 == "relation") =>
        val created = arguments.map {
          case ("asset", value) => "assetName" -> value
          case field            => field
        }
        "create_asset_link" -> Vector("body" -> Json.Obj(JsonObject(created)))
      case other => other -> arguments
    val changed = parameters.fields.toVector.map {
      case ("name", _)      => "name" -> Json.fromString(name)
      case ("arguments", _) => "arguments" -> Json.Obj(JsonObject(argued))
      case field            => field
    }
    val sent = call.fields.toVector.map {
      case ("params", _) => "params" -> Json.Obj(JsonObject(changed))
      case field         => field
    }
    writeToString(Json.Obj(JsonObject(sent)))(using JsonCodec.jsonValueCodec)

  test("media/pictures.txt: master's MCP answers through the production server"):
    val captures = MediaOracle.captures.filter(_.request.path == "/mcp")
    val steps =
      DataOracle.steps.filter(step => step.answer == "media/pictures.txt" && step.heading.startsWith("== tool "))
    assertEquals(captures.size, steps.size)
    val answered = Vector.newBuilder[(DataOracle.Step, String)]
    production("m8_served_picture_tools") { (_, send) =>
      captures.zip(steps).foreach { (capture, step) =>
        MediaOracle.restore("m8_served_picture_tools", capture.checkpoint)
        val request = String(MediaOracle.checked(capture.request.body).toArray, UTF_8)
        val reply = send(DataWorkHarness.Call.tool(adapted(send, request)))
        assertEquals(reply.status, 200, step.heading)
        answered += step -> OracleAnswer(Map.empty).tool(ResearchOracle.toolText(reply.text))
      }
    }
    val lines = DataOracle.resource("media/pictures.txt").linesIterator.toVector
    val compared = answered.result().map { (step, actual) =>
      val following = DataOracle.steps
        .filter(_.answer == step.answer)
        .find(next => next.line > step.line && next.heading.startsWith("== "))
      (step, lines.slice(step.line, following.fold(lines.size)(_.line - 1)).mkString("\n"), actual)
    }
    val (same, differing) = compared.partition((_, master, actual) => actual == master)
    val credited = same.flatMap((step, _, actual) =>
      matched(answer = step.answer, line = step.line, heading = step.heading, body = actual)
    )
    assertEquals(credited.map(_.id), ServedToolReplaySuite.pictureSteps)
    assertEquals(differing.map(_._1.id), ServedToolReplaySuite.differingPictureSteps)
    differing.foreach { (step, master, actual) =>
      assertEquals(step.status, "notYet", step.id)
      assert(ServedToolReplaySuite.explained(master = master, actual = actual), s"${step.id}\n$actual")
    }

object ServedToolReplaySuite:
  def credited(id: String): Boolean = articleSteps.contains(id) || pictureSteps.contains(id)

  def articleSteps: Vector[String] =
    Vector(1595, 1596, 1633, 1634, 1650, 1652, 1660, 1668, 1675, 1676, 2906, 2925, 2931, 2945, 2954, 2960, 4657, 4658,
      4839, 4857, 5127, 5196, 5375, 5575).map(line => s"research/articles.txt:${line.toString}")

  def pictureSteps: Vector[String] =
    Vector(2253, 2277, 2285, 2286, 2291, 2296, 2300).map(line => s"media/pictures.txt:${line.toString}")

  def differingPictureSteps: Vector[String] =
    Vector(2261, 2265, 2275, 2298).map(line => s"media/pictures.txt:${line.toString}")

  def explained(master: String, actual: String): Boolean =
    val refusal = master.startsWith("_") && master.endsWith("_") && actual == master.stripPrefix("_").stripSuffix("_")
    val emptyTable = master.startsWith("_No source ") && actual.startsWith("### 0 asset(s) · ")
    val identified = master.startsWith("# ") &&
      actual.replaceFirst("\\*\\*UID:\\*\\* UUID  \n\\*\\*Revision:\\*\\* \\d+  \n", "") == master
    refusal || emptyTable || identified
