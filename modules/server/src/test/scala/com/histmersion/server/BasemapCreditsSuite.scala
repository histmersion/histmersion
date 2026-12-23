package com.histmersion
package server

import api.data.credits.{CreditOperations, Credits}
import api.kernel.operation.Command
import domain.kernel.principal.Principal
import kernel.boundary.text.Show.shown
import util.runtime.Scope
import util.settings.Access

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec
import munit.FunSuite
import sttp.client4.{basicRequest, DefaultSyncBackend, UriContext}
import sttp.tapir.server.netty.sync.NettySyncServer

final class BasemapCreditsSuite extends FunSuite:
  private def checked(credits: Credits): Unit =
    val names = credits.values.map(_.name.shown)
    assertEquals(names.distinct, names)
    assert(names.size >= 17, names.toString)
    Vector("OpenStreetMap", "Natural Earth", "Pleiades", "GeoNames", "Wikidata", "PeriodO").foreach(name =>
      assert(names.exists(_.startsWith(name)), s"$name is credited")
    )
    credits.values.foreach { credit =>
      val name = credit.name.shown
      Vector(credit.usedFor.shown, credit.licence.shown, credit.credit.shown, credit.url.shown).foreach(text =>
        assert(text.trim.nonEmpty, s"$name has a blank field")
      )
      assert(credit.url.shown.startsWith("https://"), name)
      if Vector("CC BY", "CC0", "ODbL", "ODC-By").exists(credit.licence.shown.startsWith) then
        assert(credit.licenceUrl.exists(_.shown.startsWith("https://")), s"$name links its licence")
    }
    assert(credits.values.exists(_.onMap.shown == "true"), "some credit is shown on the map")

  test("the shared credits operation names every dataset with its licence, credit line and home page"):
    val composition = TestComposition(LibraryOracleServer.bundled, Vector.empty, TestComposition.owner).composition
    val credits = composition.creditHandlers
      .answer(CreditOperations.List, (), Principal.Local)
      .getOrElse(fail("credits were refused"))
    checked(credits)

  test("REST, MCP and the CLI catalogue expose the same complete credits"):
    val loopback = Access.Written("127.0.0.0/8").network.getOrElse(fail("no network"))
    val composition = TestComposition(LibraryOracleServer.bundled, Vector(loopback), TestComposition.owner).composition
    val options = composition.options
    val endpoints = composition.served.toList
    val direct = composition.creditHandlers
      .answer(CreditOperations.List, (), Principal.Local)
      .getOrElse(fail("credits were refused"))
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
        assertEquals(credits, direct)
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
