package com.histmersion.server

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import com.histmersion.plugin.api.{
  CataloguePage,
  CatalogueQuery,
  EventCatalogue,
  GazetteerPlace,
  GazetteerRights,
  GazetteerSource,
  Http,
  Licence,
  Plugin,
  Registry
}
import com.histmersion.util.plugins.{PluginSet, Staged}
import com.histmersion.util.runtime.{Live, Scope}
import com.histmersion.util.settings.Access
import hearth.kindlings.optics.syntax.*
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec
import munit.FunSuite
import scala.io.Source
import sttp.client4.{basicRequest, DefaultSyncBackend, UriContext}
import sttp.tapir.server.netty.sync.NettySyncServer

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

  private def parsed(text: String): Json = readFromString(text)(using JsonCodec.jsonValueCodec)
  private def fixture: Json =
    val source = Source.fromResource("contract/plugins.json")
    try parsed(source.mkString)
    finally source.close()

  test("plugins.json lists both registered kinds through the real HTTP composition"):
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
      writeToString(fixture)(using JsonCodec.jsonValueCodec)
    )

object PluginsListingSuite:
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
