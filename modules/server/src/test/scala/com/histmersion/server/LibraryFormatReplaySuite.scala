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

final class LibraryFormatReplaySuite extends FunSuite:
  override val munitTimeout: Duration = Duration(5, "min")

  private def oracle: Map[String, String] =
    OracleAnswer.blocks(LibraryOracle.resource("sources.txt")).map(block => block.name -> block.answer).toMap

  private def parsed(body: String): Json = readFromString(body)(using JsonCodec.jsonValueCodec)
  private def field(json: Json, name: String): Json = json.asObject.flatMap(_(name)).getOrElse(fail(s"missing $name"))
  private def laid(json: Json): String = OracleAnswer.laidOut(OracleAnswer.sorted(json))

  test("master's source formatting oracle lines agree over HTTP, including guarded repairs"):
    TestDatabase.scratch("formatreplay") { settings =>
      TestDatabase.opened(settings, Instance.Holder("library-format-replay")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        TestDatabase.scripted(suite = "formatreplay", script = LibraryOracle.resource("fixture-crafted.sql"))
        LibraryOracleServer.served(database) { (client, port) =>
          def send(method: Method, path: String, body: String = ""): (Int, String) =
            val answer = basicRequest
              .method(method, Uri.unsafeParse(s"http://127.0.0.1:$port/api/sources/$path"))
              .header("Content-Type", "application/json")
              .body(body)
              .send(client)
            (answer.code.code, answer.body.merge)
          def same(step: String, method: Method, path: String): FormatReport =
            val (status, body) = send(method, path)
            assertEquals(OracleAnswer(Map.empty).of(status, body), oracle(step), step)
            readFromString[FormatReport](body)
          val _ = same(step = "GET /api/sources/zqalpha1990_tell/lint", Method.GET, path = "zqalpha1990_tell/lint")
          val subject = "zqgamma1975_kings"
          val before = send(Method.GET, path = subject)._2
          val (status, refusal) = send(Method.PATCH, s"$subject?strict=true", """{"notes":"<div> never closed"}""")
          assertEquals(status, 400)
          val wanted = parsed(oracle("PATCH strict, a formatting error").stripPrefix("400 "))
          val errors = field(parsed(refusal), "problems").asArray.getOrElse(fail("no problems"))
          val masterErrors = field(wanted, "problems").asArray.getOrElse(fail("no master problems"))
          assertEquals(laid(field(errors.head, "text")), laid(field(masterErrors.head, "text")))
          assertEquals(send(Method.GET, path = subject)._2, before)
          val (written, body) =
            send(Method.PATCH, subject, """{"notes":"\\[\\[zqalpha1990_tell\\]\\] and a bare zqbeta2001_cove"}""")
          assertEquals(written, 200)
          val master = parsed(oracle("notes with a formatting problem (no strict)").stripPrefix("200 "))
          assertEquals(laid(field(parsed(body), "formatting")), laid(field(master, "formatting")))
          assertEquals(
            laid(field(field(parsed(body), "source"), "notes")),
            laid(field(field(master, "source"), "notes"))
          )
          val _ = same(step = "GET lint", Method.GET, path = s"$subject/lint")
          val fixed = same(step = "POST lint/fix", Method.POST, path = s"$subject/lint/fix")
          assertEquals(fixed.fixed.size, 1)
          val afterBody = send(Method.GET, path = subject)._2
          val after = parsed(afterBody)
          assertEquals(
            field(field(after, "source"), "notes").asString,
            Some("[[zqalpha1990_tell]] and a bare zqbeta2001_cove")
          )
          val untouched = Vector("findings")
          untouched.foreach(name => assertEquals(laid(field(after, name)), laid(field(parsed(body), name))))
          val fields = Vector("summary", "ocrMarkdown", "title", "status", "tags")
          fields.foreach(name =>
            assertEquals(laid(field(field(after, "source"), name)), laid(field(field(parsed(body), "source"), name)))
          )
          val again = readFromString[FormatReport](send(Method.POST, path = s"$subject/lint/fix")._2)
          assertEquals(again.fixed, Vector.empty)
          assertEquals(send(Method.GET, path = subject)._2, afterBody)
        }
      }
    }
