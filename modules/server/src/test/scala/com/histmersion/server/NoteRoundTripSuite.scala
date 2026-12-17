package com.histmersion
package server

import domain.library.oracle.LibraryOracle
import domain.library.sources.{Body, Source}
import kernel.Newtype
import kernel.boundary.text.Show.shown
import util.database.{Instance, TestDatabase}

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.jsoniterjson.{Json, JsonObject}
import hearth.kindlings.jsoniterjson.codec.JsonCodec
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite
import sttp.client4.{basicRequest, SyncBackend}
import sttp.model.Uri

import scala.concurrent.duration.Duration

final class NoteRoundTripSuite extends FunSuite:
  override val munitTimeout: Duration = Duration(5, "min")

  private def parsed(text: String): Json = readFromString(text)(using JsonCodec.jsonValueCodec)

  private def laidOut(text: String): String = OracleAnswer.laidOut(OracleAnswer.sorted(unstamped(parsed(text))))

  private object Normalized extends Newtype[String, Pure]:
    def body(raw: String, title: String): Json =
      val text: T = carry(raw)
      val heading: T = carry(title)
      val normalized = Body.Text.lift.carried(text).normalized(Source.Title.lift.carried(heading))
      Json.Str(normalized.shown)

  private def normalized(shown: Json): Json = shown match
    case Json.Obj(fields) =>
      Json.Obj(JsonObject(fields.fields.map {
        case ("source", Json.Obj(source)) =>
          val title = source("title").flatMap(_.asString).getOrElse(fail("no source title"))
          "source" -> Json.Obj(JsonObject(source.fields.map {
            case ("ocrMarkdown", Json.Str(body)) => "ocrMarkdown" -> Normalized.body(raw = body, title = title)
            case other                           => other
          }))
        case other => other
      }))
    case other => other

  private def expected(text: String): String =
    OracleAnswer.laidOut(OracleAnswer.sorted(unstamped(normalized(parsed(text)))))

  private def unstamped(shown: Json): Json = shown match
    case Json.Obj(fields) =>
      Json.Obj(JsonObject(fields.fields.map {
        case ("source", Json.Obj(source)) =>
          "source" -> Json.Obj(JsonObject(source.fields.filterNot((key, _) => key == "updatedAt")))
        case other => other
      }))
    case other => other

  private def got(backend: SyncBackend, port: Int, path: String): String =
    val answer = basicRequest.get(Uri.unsafeParse(s"http://127.0.0.1:$port$path")).send(backend)
    assertEquals(answer.code.code, 200, answer.body.merge)
    answer.body.merge

  private def imported(backend: SyncBackend, port: Int, note: String, scan: Option[Json]): String =
    val fields = Vector("text" -> Json.Str(note), "force" -> Json.Bool(true)) ++ scan.map("body" -> _).toVector
    val body = writeToString(Json.obj(fields*))(using JsonCodec.jsonValueCodec)
    val answer = basicRequest
      .post(Uri.unsafeParse(s"http://127.0.0.1:$port/api/sources/import"))
      .header("Content-Type", "application/json")
      .body(body)
      .send(backend)
    s"${answer.code.code} ${answer.body.merge}"

  private def scanOf(shown: Json): Option[Json] =
    shown.asObject.flatMap(_("source")).flatMap(_.asObject).flatMap(_("ocrMarkdown")).filter(_.asString.isDefined)

  private def citekeys(listed: String): Vector[String] =
    parsed(listed).asArray.toVector.flatten.flatMap(_.asString)

  private def roundTrips: Vector[String] =
    TestDatabase.scratch("noteroundtrip") { settings =>
      TestDatabase.opened(settings, Instance.Holder("library-note-round-trip")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        TestDatabase.scripted(suite = "noteroundtrip", script = LibraryOracle.resource("fixture-crafted.sql"))
        LibraryOracleServer.served(database) { (client, port) =>
          val all = citekeys(got(client, port, "/api/citekeys"))
          assert(all.nonEmpty)
          all.flatMap { citekey =>
            val before = got(client, port, s"/api/sources/$citekey")
            val note = got(client, port, s"/api/sources/$citekey/export")
            val answer = imported(client, port, note, scanOf(parsed(before)))
            val after = got(client, port, s"/api/sources/$citekey")
            Option.when(!answer.startsWith("200 ") || expected(before) != laidOut(after))(
              s"$citekey: $answer\n--- before\n$before\n--- after\n$after"
            )
          }
        }
      }
    }

  test("exported notes preserve source metadata and findings and normalize the supplied OCR on import"):
    assertEquals(roundTrips.mkString("\n\n"), "")

  test("the mirror places every source under sources/ and serves the source's own exported note for it"):
    TestDatabase.scratch("notemirror") { settings =>
      TestDatabase.opened(settings, Instance.Holder("library-note-mirror")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        TestDatabase.scripted(suite = "notemirror", script = LibraryOracle.resource("fixture-crafted.sql"))
        LibraryOracleServer.served(database) { (client, port) =>
          val all = citekeys(got(client, port, "/api/citekeys"))
          val files = parsed(got(client, port, "/api/mirror")).asObject
            .flatMap(_("files"))
            .flatMap(_.asArray)
            .getOrElse(fail("no mirror files"))
            .flatMap(_.asObject)
            .filter(_("name").flatMap(_.asString).contains("sources"))
          assertEquals(files.flatMap(_("path")).flatMap(_.asString), all.map(citekey => s"sources/$citekey.md"))
          all.foreach { citekey =>
            assertEquals(
              got(client, port, s"/api/mirror/sources/$citekey"),
              got(client, port, s"/api/sources/$citekey/export"),
              citekey
            )
          }
          val unknown = basicRequest.get(Uri.unsafeParse(s"http://127.0.0.1:$port/api/mirror/goals/zz")).send(client)
          assertEquals(unknown.code.code, 404)
        }
      }
    }
