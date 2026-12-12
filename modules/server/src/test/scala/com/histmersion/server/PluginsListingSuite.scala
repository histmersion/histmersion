package com.histmersion
package server

import plugin.api.{
  CataloguePage,
  CatalogueQuery,
  EventCatalogue,
  GazetteerPlace,
  GazetteerRights,
  GazetteerSource,
  Http,
  Licence,
  Plugin,
  Registry,
  SiteTypeRefiner
}
import util.plugins.{PluginSet, Staged}
import util.runtime.{Live, Scope}
import util.settings.Access

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec
import hearth.kindlings.optics.syntax.*
import munit.FunSuite
import sttp.client4.{basicRequest, DefaultSyncBackend, UriContext}
import sttp.tapir.server.netty.sync.NettySyncServer

import scala.io.Source

final class PluginsListingSuite extends FunSuite:
  private val id = Plugin.Info.Id("fixture-catalogue")
  private val info = Plugin.Info(id, Plugin.Info.Version("1.0.0"), Plugin.Spi.current)
  private def set: PluginSet = PluginSet.empty
    .modify(_.plugins)
    .setTo(Vector(PluginSet.Entry(info, PluginSet.Status.Registered)))
    .modify(_.catalogues)
    .setTo(Vector(Staged.Contribution[EventCatalogue](id, Registry.Id("fixture-events"), PluginsListingSuite.Events())))
    .modify(_.gazetteers)
    .setTo(
      Vector(Staged.Contribution[GazetteerSource](id, Registry.Id("fixture-places"), PluginsListingSuite.Places()))
    )
    .modify(_.refiners)
    .setTo(
      Vector(Staged.Contribution[SiteTypeRefiner](id, Registry.Id("fixture-sites"), PluginsListingSuite.Refiner()))
    )

  private def parsed(text: String): Json = readFromString(text)(using JsonCodec.jsonValueCodec)
  private def fixture: Json =
    val source = Source.fromResource("contract/plugins.json")
    try parsed(source.mkString)
    finally source.close()

  private def currentSpi(json: Json): Json = json match
    case Json.Obj(fields) =>
      Json.obj(fields.fields.map { (key, value) =>
        key -> (if key == "spiVersion" then parsed(Plugin.Spi.current.plain.toString) else currentSpi(value))
      }*)
    case Json.Arr(values)                                     => Json.Arr(values.map(currentSpi))
    case Json.Null | Json.Bool(_) | Json.Num(_) | Json.Str(_) => json

  test("plugins.json lists catalogue, gazetteer and refiner kinds through the real HTTP composition"):
    val loopback = Access.Written("127.0.0.0/8").network.getOrElse(fail("no network"))
    val composition = TestComposition(
      "histmersion.server.port = 8000",
      Vector(loopback),
      TestComposition.owner,
      plugins = Live.fixed(set)
    ).composition
    val options = composition.options
    val endpoints = composition.endpoints.toList
    val found = Scope.supervised {
      val binding = summon[Scope].lending(
        NettySyncServer(options)
          .host("127.0.0.1")
          .port(0)
          .addEndpoints(endpoints)
          .start()
      )
      val backend = DefaultSyncBackend()
      try
        val response = basicRequest.get(uri"http://127.0.0.1:${binding.port}/api/plugins").send(backend)
        assertEquals(response.code.code, 200)
        parsed(response.body.fold(identity, identity))
      finally backend.close()
    }
    assertEquals(
      writeToString(found)(using JsonCodec.jsonValueCodec),
      writeToString(currentSpi(fixture))(using JsonCodec.jsonValueCodec)
    )

  test("the plugins MCP tool executes the listing and includes all three contribution kinds"):
    val loopback = Access.Written("127.0.0.0/8").network.getOrElse(fail("no network"))
    val composition = TestComposition(
      "histmersion.server.port = 8000",
      Vector(loopback),
      TestComposition.owner,
      plugins = Live.fixed(set)
    ).composition
    val body = Scope.supervisedWith(composition) {
      val binding = summon[Scope].lendingWith(composition)(
        NettySyncServer(composition.options).host("127.0.0.1").port(0).addEndpoints(composition.served.toList).start()
      )
      val backend = DefaultSyncBackend()
      try
        val response = basicRequest
          .post(uri"http://127.0.0.1:${binding.port}/mcp")
          .header("Content-Type", "application/json")
          .header("Accept", "application/json, text/event-stream")
          .body("""{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"plugins","arguments":{}}}""")
          .send(backend)
        assertEquals(response.code.code, 200)
        response.body.fold(identity, identity)
      finally backend.close()
    }
    assert(body.contains("event-catalogue:fixture-events"), body)
    assert(body.contains("gazetteer-source:fixture-places"), body)
    assert(body.contains("site-type-refiner:fixture-sites"), body)
    assert(!body.contains("\"isError\":true"), body)

object PluginsListingSuite:
  final class Refiner extends SiteTypeRefiner:
    def requestIntervalMs: EventCatalogue.RequestIntervalMs = EventCatalogue.RequestIntervalMs(0)
    def refine(
        sites: Vector[SiteTypeRefiner.Site],
        http: Http^
    ): Either[Plugin.Failure, Vector[SiteTypeRefiner.Result]] =
      Left(Plugin.Failure.NotFound)

  final class Events extends EventCatalogue:
    def title: EventCatalogue.Title = EventCatalogue.Title("Crafted")
    def licence: Licence = Licence("CC0-1.0")
    def citation: EventCatalogue.Citation = EventCatalogue.Citation("Crafted fixture")
    def home: EventCatalogue.Home = EventCatalogue.Home("https://example.org")
    def parts(query: CatalogueQuery): Vector[EventCatalogue.ReadPart] = Vector.empty
    def read(part: EventCatalogue.ReadPart, query: CatalogueQuery, http: Http^): Either[Plugin.Failure, CataloguePage] =
      Left(Plugin.Failure.NotFound)

  final class Places extends GazetteerSource:
    def title: GazetteerSource.Title = GazetteerSource.Title("Crafted")
    def rights: GazetteerRights = GazetteerRights(Licence("CC0-1.0"), GazetteerRights.Credit("Crafted fixture"))
    def fetch(http: Http^): Either[Plugin.Failure, Vector[GazetteerPlace]] = Left(Plugin.Failure.NotFound)
