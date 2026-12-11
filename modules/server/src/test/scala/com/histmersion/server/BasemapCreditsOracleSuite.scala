package com.histmersion
package server

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import com.histmersion.api.data.credits.{CreditOperations, Credits}
import com.histmersion.api.kernel.operation.Command
import com.histmersion.domain.kernel.principal.Principal
import com.histmersion.kernel.boundary.text.Show.shown
import com.histmersion.util.runtime.Scope
import com.histmersion.util.settings.Access
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec
import java.nio.charset.StandardCharsets.UTF_8
import munit.FunSuite
import sttp.client4.{basicRequest, DefaultSyncBackend, UriContext}
import sttp.tapir.server.netty.sync.NettySyncServer

final class BasemapCreditsOracleSuite extends FunSuite:
  private def original: Vector[String] =
    val input = getClass.getResourceAsStream("/oracle/basemap/master-acquisition-licence.txt")
    val lines = try String(input.readAllBytes(), UTF_8).linesIterator.toVector
    finally input.close()
    val section = lines.dropWhile(_ != "== the datasets' credits").drop(1)
    section.takeWhile(!_.startsWith("== ")).filter(_.nonEmpty)

  private def rows(credits: Credits): Vector[String] =
    credits.values.map(credit =>
      Vector(
        credit.name.shown,
        credit.usedFor.shown,
        credit.licence.shown,
        credit.licenceUrl.fold("-")(_.shown),
        credit.credit.shown,
        credit.url.shown,
        credit.onMap.shown
      ).mkString(" | ")
    )
  private def checked(credits: Credits): Unit =
    assertEquals(original.size, 17)
    assertNoDiff(rows(credits).mkString("", "\n", "\n"), original.mkString("", "\n", "\n"))

  test("the shared credits operation retains every original dataset field in order"):
    val composition = TestComposition(LibraryOracleServer.bundled, Vector.empty, TestComposition.owner).composition
    val credits = composition.creditHandlers
      .answer(CreditOperations.List, (), Principal.Local)
      .getOrElse(fail("credits were refused"))
    checked(credits)

  test("REST, MCP and the CLI catalogue expose the same complete original credits"):
    val loopback = Access.Written("127.0.0.0/8").network.getOrElse(fail("no network"))
    val composition = TestComposition(LibraryOracleServer.bundled, Vector(loopback), TestComposition.owner).composition
    val options = composition.options
    val endpoints = composition.served.toList
    Scope.supervised {
      val binding = summon[Scope].lending(
        NettySyncServer(options).host("127.0.0.1").port(0).addEndpoints(endpoints).start()
      )
      val backend = DefaultSyncBackend()
      try
        val rest = basicRequest.get(uri"http://127.0.0.1:${binding.port}/api/data/credits").send(backend)
        assertEquals(rest.code.code, 200)
        val credits = readFromString[Credits](rest.body.fold(identity, identity))
        checked(credits)
        val commands = basicRequest.get(uri"http://127.0.0.1:${binding.port}/api/commands").send(backend)
        assertEquals(commands.code.code, 200)
        val listing = readFromString[Command.Listing](commands.body.fold(identity, identity))
        val command = listing.commands
          .find(_.words.map(_.shown) == Vector("data", "credits"))
          .getOrElse(fail("credits are absent from the CLI catalogue"))
        assertEquals(command.method, Command.Method.Get)
        assertEquals(command.path.map(_.text.shown), Vector("api", "data", "credits"))
        assertEquals(command.body, Command.Body.Empty)
        val mcp = basicRequest
          .post(uri"http://127.0.0.1:${binding.port}/mcp")
          .header("Content-Type", "application/json")
          .header("Accept", "application/json, text/event-stream")
          .body("""{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"data_credits","arguments":{}}}""")
          .send(backend)
        assertEquals(mcp.code.code, 200)
        val answer = readFromString[Json](mcp.body.fold(identity, identity))(using JsonCodec.jsonValueCodec)
        val result = answer.asObject.flatMap(_("result")).flatMap(_.asObject)
        val text = result
          .flatMap(_("content"))
          .flatMap(_.asArray)
          .flatMap(_.headOption)
          .flatMap(_.asObject)
          .flatMap(_("text"))
          .flatMap(_.asString)
          .getOrElse(fail("no MCP credits"))
        assertNoDiff(text, CreditOperations.markdown(CreditOperations.List, (), credits).shown)
      finally backend.close()
    }
