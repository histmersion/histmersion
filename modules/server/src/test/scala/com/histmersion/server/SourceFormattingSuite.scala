package com.histmersion
package server

import api.library.formatting.FormatReport
import domain.library.oracle.LibraryOracle
import util.database.{Instance, TestDatabase}

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec
import munit.FunSuite
import sttp.client4.basicRequest
import sttp.model.{Method, Uri}

import scala.concurrent.duration.Duration

final class SourceFormattingSuite extends FunSuite:
  override val munitTimeout: Duration = Duration(5, "min")

  private def parsed(body: String): Json = readFromString(body)(using JsonCodec.jsonValueCodec)
  private def field(json: Json, name: String): Json = json.asObject.flatMap(_(name)).getOrElse(fail(s"missing $name"))
  private def laid(json: Json): String = OracleAnswer.laidOut(OracleAnswer.sorted(json))

  test(
    "a strict patch with a formatting error writes nothing; a lenient one is reported, and lint/fix repairs only it"
  ):
    TestDatabase.scratch("sourceformatting") { settings =>
      TestDatabase.opened(settings, Instance.Holder("source-formatting")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        TestDatabase.scripted(suite = "sourceformatting", script = LibraryOracle.resource("fixture-crafted.sql"))
        LibraryOracleServer.served(database) { (client, port) =>
          def send(method: Method, path: String, body: String = ""): (Int, String) =
            val answer = basicRequest
              .method(method, Uri.unsafeParse(s"http://127.0.0.1:$port/api/sources/$path"))
              .header("Content-Type", "application/json")
              .body(body)
              .send(client)
            (answer.code.code, answer.body.merge)
          def report(method: Method, path: String): FormatReport =
            val (status, body) = send(method, path)
            assertEquals(status, 200, body)
            readFromString[FormatReport](body)
          val _ = report(Method.GET, path = "zqalpha1990_tell/lint")
          val subject = "zqgamma1975_kings"
          val before = send(Method.GET, path = subject)._2
          val (status, refusal) = send(Method.PATCH, s"$subject?strict=true", """{"notes":"<div> never closed"}""")
          assertEquals(status, 400)
          assert(refusal.contains("html-tag") && refusal.contains("<div>"), refusal)
          assertEquals(send(Method.GET, path = subject)._2, before)
          val (written, body) =
            send(Method.PATCH, subject, """{"notes":"\\[\\[zqalpha1990_tell\\]\\] and a bare zqbeta2001_cove"}""")
          assertEquals(written, 200)
          assert(field(parsed(body), "formatting").asArray.exists(_.nonEmpty), body)
          assertEquals(report(Method.GET, path = s"$subject/lint").issues.nonEmpty, true)
          val fixed = report(Method.POST, path = s"$subject/lint/fix")
          assertEquals(fixed.fixed.size, 1)
          val afterBody = send(Method.GET, path = subject)._2
          val after = parsed(afterBody)
          assertEquals(
            field(field(after, "source"), "notes").asString,
            Some("[[zqalpha1990_tell]] and a bare zqbeta2001_cove")
          )
          assertEquals(laid(field(after, "findings")), laid(field(parsed(body), "findings")))
          Vector("summary", "ocrMarkdown", "title", "status", "tags").foreach(name =>
            assertEquals(laid(field(field(after, "source"), name)), laid(field(field(parsed(body), "source"), name)))
          )
          assertEquals(report(Method.POST, path = s"$subject/lint/fix").fixed, Vector.empty)
          assertEquals(send(Method.GET, path = subject)._2, afterBody)
        }
      }
    }
