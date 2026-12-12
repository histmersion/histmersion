package com.histmersion
package plugins.gazetteers

import plugin.api.{Json, Plugin}
import plugin.testkit.{HttpMode, PluginHarness}
import util.plugins.CopyLimit
import util.storage.Root

import java.time.{Clock, Duration, Instant, ZoneOffset}

import scala.io.Source

final class GazetteerKit(loader: ClassLoader):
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
        PluginHarness.Host.none,
        CopyLimit(1048576L)
      )
    )(use)

  def fixture(name: String): Json =
    val source = Source.fromResource(s"gazetteers/$name")
    try Json.parse(source.mkString).fold(why => throw IllegalArgumentException(why.toString), identity)
    finally source.close()

  def replay(name: String): HttpMode = HttpMode.Replay(GazetteerKit.Directory.root(name))

object GazetteerKit:
  type Directory = Directory.T
  object Directory extends Plugin.Value[String]:
    def root(name: String): Root = Root.lift.carried(of(s"src/test/recordings/$name"))
