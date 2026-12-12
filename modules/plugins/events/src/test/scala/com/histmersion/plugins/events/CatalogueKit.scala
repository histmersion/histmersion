package com.histmersion
package plugins.events

import plugin.api.{Json, Plugin}
import plugin.testkit.{HttpMode, PluginHarness}
import util.plugins.CopyLimit
import util.storage.Root

import java.time.{Clock, Duration, Instant, ZoneOffset}

import scala.io.Source

final class CatalogueKit(loader: ClassLoader):
  private def host: PluginHarness.Host = PluginHarness.Host("""histmersion.events {
    min-year = -12000
    gvp { url = "https://webservices.volcano.si.edu/geoserver/GVP-VOTW/ows", page-size = 5000, window-years = 1000, request-interval-ms = 0, floor-year = -9700 }
    noaa { url = "https://www.ngdc.noaa.gov/hazel/hazard-service/api/v1", page-size = 200, request-interval-ms = 0, datasets = "earthquakes,volcanoes,tsunamis" }
    wikidata { sparql-url = "https://query.wikidata.org/sparql", request-interval-ms = 60000, classes = "Q188055:siege", languages = "en" }
  }""")

  def run[A](
      id: Plugin.Info.Id,
      mode: HttpMode = HttpMode.offline,
      block: PluginHarness.Block = PluginHarness.Block("")
  )(use: PluginHarness => A) =
    PluginHarness.run(
      id,
      block,
      mode,
      PluginHarness.Site(
        Map.empty,
        Clock.fixed(Instant.parse("2026-12-07T12:00:00Z"), ZoneOffset.UTC),
        Duration.ofSeconds(5L),
        loader,
        host,
        CopyLimit(1048576L)
      )
    )(use)

  def fixture(name: String): Json =
    val source = Source.fromResource(s"events/$name")
    try Json.parse(source.mkString).fold(why => throw IllegalArgumentException(why.toString), identity)
    finally source.close()

  def replay(name: String): HttpMode = HttpMode.Replay(CatalogueKit.Directory.root(name))

object CatalogueKit:
  type Directory = Directory.T
  object Directory extends Plugin.Value[String]:
    def root(name: String): Root = Root.lift.carried(of(s"src/test/recordings/$name"))
