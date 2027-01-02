package com.histmersion
package server

import api.library.formatting.{FormatIssue, FormatReport, FormatRule}
import api.library.sources.Source
import kernel.boundary.text.Show.shown
import util.runtime.Scope
import util.settings.{Access, Roles}

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import munit.FunSuite
import sttp.client4.{basicRequest, DefaultSyncBackend}
import sttp.model.{Method, Uri}
import sttp.tapir.server.netty.sync.NettySyncServer

final class LibraryFormatHttpSuite extends FunSuite:
  private def served[A](role: Roles.Name = TestLibraryDefaults.owner)(
      work: ((Method, String, String) => (Int, String)) -> A
  ): A =
    val loopback = Access.Written("127.0.0.0/8").network.getOrElse(fail("no network"))
    val composition = TestLibraryComposition.Boot(TestLibraryDefaults.bundled, Vector(loopback), role).composition
    val server = NettySyncServer(composition.options)
      .host("127.0.0.1")
      .port(0)
      .addEndpoints(composition.served.toList)
    Scope.supervisedWith(composition) {
      val binding = summon[Scope].lendingWith(composition)(server.start())
      val client = DefaultSyncBackend()
      try
        work((method, path, body) =>
          val response = basicRequest
            .method(method, Uri.unsafeParse(s"http://127.0.0.1:${binding.port}$path"))
            .header("Content-Type", "application/json")
            .body(body)
            .send(client)
          (response.code.code, response.body.merge)
        )
      finally client.close()
    }

  private def source: String = "/api/sources/zqformat2026_notes"

  test("strict puts refuse errors without writing; warnings and the stored scan are accepted"):
    served() { send =>
      val refused =
        send(Method.PUT, s"$source?strict=true", """{"title":"Formatting","summary":"A ** bad** summary."}""")
      assertEquals(refused._1, 400)
      assert(refused._2.contains("refused (strict): 1 formatting error"), refused._2)
      assertEquals(send(Method.GET, source, "")._1, 404)
      val written = send(
        Method.PUT,
        s"$source?strict=true",
        """{"title":"Formatting","notes":"See [[zqmissing2026_notes]].","body":"<div> never closed"}"""
      )
      assertEquals(written._1, 200, written._2)
      val shown = readFromString[Source.Shown](written._2)
      assertEquals(shown.formatting.map(_.rule), Vector(FormatRule.WikilinkUnresolved))
      assertEquals(shown.formatting.map(_.severity), Vector(FormatIssue.Severity.Warning))
      val report = readFromString[FormatReport](send(Method.GET, s"$source/lint", "")._2)
      assertEquals(report.issues, shown.formatting)
    }

  test("strict patches judge only supplied texts, and reject before changing any part"):
    served() { send =>
      val written = send(Method.PUT, source, """{"title":"Formatting","notes":"<div> never closed"}""")
      assertEquals(written._1, 200, written._2)
      assertEquals(send(Method.PATCH, s"$source?strict=true", """{"tags":{"add":["zq-format"]}}""")._1, 200)
      val before = send(Method.GET, source, "")._2
      val refused = send(
        Method.PATCH,
        s"$source?strict=true",
        """{"summary":"A ** bad** summary.","tags":{"add":["zq-refused"]}}"""
      )
      assertEquals(refused._1, 400, refused._2)
      assertEquals(send(Method.GET, source, "")._2, before)
      assertEquals(send(Method.PATCH, s"$source?strict=true", """{"summary":"","notes":""}""")._1, 200)
      assertEquals(readFromString[FormatReport](send(Method.GET, s"$source/lint", "")._2).issues, Vector.empty)
    }

  test("source JSON, lint and fixes agree through a former citekey, with summary before notes"):
    served() { send =>
      val written = send(
        Method.PUT,
        source,
        """{"title":"Formatting","summary":"A ** bad** summary.","notes":"See &amp;amp; and [[zqmissing2026_notes]].","body":"<div> never closed","findings":[{"claim":"A fixture claim."}]}"""
      )
      assertEquals(written._1, 200, written._2)
      val shown = readFromString[Source.Shown](written._2)
      assertEquals(
        shown.formatting.map(_.field),
        Vector(FormatIssue.Field.Summary, FormatIssue.Field.Notes, FormatIssue.Field.Notes)
      )
      assertEquals(send(Method.POST, s"$source/rename", """{"newCitekey":"zqformat2026_revised"}""")._1, 200)
      val current = "/api/sources/zqformat2026_revised"
      val before = readFromString[Source.Shown](send(Method.GET, current, "")._2)
      val fixed = send(Method.POST, s"$source/lint/fix", "")
      assertEquals(fixed._1, 200, fixed._2)
      val report = readFromString[FormatReport](fixed._2)
      assertEquals(report.subject, FormatReport.Subject("zqformat2026_revised"))
      assertEquals(report.fixed.size, 2)
      assertEquals(report.issues.map(_.rule), Vector(FormatRule.WikilinkUnresolved))
      val after = readFromString[Source.Shown](send(Method.GET, current, "")._2)
      assertEquals(after.source.summary.map(_.shown), Some("A **bad** summary."))
      assertEquals(after.source.notes.map(_.shown), Some("See &amp; and [[zqmissing2026_notes]]."))
      assertEquals(after.source.ocrMarkdown, before.source.ocrMarkdown)
      assertEquals(after.findings.map(_.uid), before.findings.map(_.uid))
      assertEquals(after.formatting, Vector.empty)
      assertEquals(readFromString[FormatReport](send(Method.GET, s"$source/lint", "")._2).issues, report.issues)
      assertEquals(readFromString[FormatReport](send(Method.POST, s"$source/lint/fix", "")._2).fixed, Vector.empty)
      assertEquals(send(Method.GET, "/api/sources/zqmissing2026_notes/lint", "")._1, 404)
      assertEquals(send(Method.POST, "/api/sources/zqmissing2026_notes/lint/fix", "")._1, 404)
    }

  test("strict refusal keeps the first five errors and counts the rest"):
    served() { send =>
      val notes = Vector.fill(7)("##Broken").mkString("\\n\\n")
      val refused = send(Method.PUT, s"$source?strict=true", s"""{"title":"Formatting","notes":"$notes"}""")
      assertEquals(refused._1, 400, refused._2)
      assert(refused._2.contains("7 formatting errors"), refused._2)
      assert(refused._2.contains("; … and 2 more"), refused._2)
      assert(!refused._2.contains("notes L11:1"), refused._2)
    }

  test("MCP projects the strict gate and formatting notice from the source operation"):
    served() { send =>
      def call(strict: Boolean): String =
        s"""{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"put_source","arguments":{"citekey":"zqformat2026_notes","body":{"title":"Formatting","notes":"A ** bad** line."},"strict":$strict}}}"""
      val refused = send(Method.POST, "/mcp", call(strict = true))
      assert(refused._2.contains("refused (strict)"), refused._2)
      assertEquals(send(Method.GET, source, "")._1, 404)
      val written = send(Method.POST, "/mcp", call(strict = false))
      assert(written._2.contains("## Formatting: 1 formatting problem"), written._2)
      assert(written._2.contains("notes L1:3"), written._2)
    }

  test("a caller without library grants can neither lint nor repair"):
    served(TestLibraryDefaults.reader) { send =>
      assertEquals(send(Method.GET, s"$source/lint", "")._1, 403)
      assertEquals(send(Method.POST, s"$source/lint/fix", "")._1, 403)
    }
