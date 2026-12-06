package com.histmersion.server

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import com.histmersion.domain.library.oracle.LibraryOracle
import com.histmersion.util.database.{Instance, TestDatabase}
import hearth.kindlings.jsoniterjson.{Json, JsonObject}
import hearth.kindlings.jsoniterjson.codec.JsonCodec
import munit.FunSuite
import scala.concurrent.duration.Duration
import sttp.client4.{basicRequest, SyncBackend}
import sttp.model.Uri

final class NoteRoundTripSuite extends FunSuite:
  override val munitTimeout: Duration = Duration(5, "min")

  private def parsed(text: String): Json = readFromString(text)(using JsonCodec.jsonValueCodec)

  private def laidOut(text: String): String = OracleAnswer.laidOut(OracleAnswer.sorted(unstamped(parsed(text))))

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
        TestDatabase.scripted("noteroundtrip", LibraryOracle.resource("fixture-crafted.sql"))
        LibraryOracleServer.served(database) { (client, port) =>
          val all = citekeys(got(client, port, "/api/citekeys"))
          assert(all.nonEmpty)
          all.flatMap { citekey =>
            val before = got(client, port, s"/api/sources/$citekey")
            val note = got(client, port, s"/api/sources/$citekey/export")
            val answer = imported(client, port, note, scanOf(parsed(before)))
            val after = got(client, port, s"/api/sources/$citekey")
            Option.when(!answer.startsWith("200 ") || laidOut(before) != laidOut(after))(
              s"$citekey: $answer\n--- before\n$before\n--- after\n$after"
            )
          }
        }
      }
    }

  test("every source's exported note imports back into the same source, its findings with it, only stamped anew"):
    assertEquals(roundTrips.mkString("\n\n"), "")
