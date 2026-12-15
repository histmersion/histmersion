package com.histmersion
package server

import config.plugins.PluginsConfig
import domain.kernel.entity.IdSource
import plugin.api.{Log, Plugin}
import util.http.Http
import util.plugins.{PluginHost, PluginSet, ProviderCalled}
import util.plugins.guard.Guarded
import util.process.Processes

import org.ekrich.config.ConfigFactory
import scribe.Logger

import java.time.{Clock, Duration}

@main def mediaNativeSmoke(): Unit =
  val loader = classOf[Plugin].getClassLoader
  val guard = Guarded(Duration.ofSeconds(30), Clock.systemUTC(), ProviderCalled.Journal.none)
  val discovered = guard.discover(loader)
  val expected = Set("wikidata", "depicts", "met", "cleveland", "aic", "loc", "pleiades", "opencontext")
  val settings = ConfigFactory.parseResources(loader, "reference.conf").resolve()
  val configuration = PluginsConfig.of(settings, Map.empty)
  val log = new Log:
    def info(line: Log.Line): Unit = Logger.root.info(line.plain)
    def warn(line: Log.Line): Unit = Logger.root.warn(line.plain)
  val outbound = Http.scripted(_ => throw IllegalStateException("media registration contacted the network"))
  val host = PluginHost(
    guard,
    _ => log,
    outbound,
    Processes.launching(Map.empty),
    IdSource.counting(Clock.systemUTC().instant())
  )
  val set = host.generation(discovered, configuration, PluginSet.empty, PluginSet.Rebuild.Everything)
  if set.media.map(_.id.plain).toSet != expected then throw IllegalStateException("native media registrations")
  if set.plugins.count(_.info.id.plain.startsWith("media-")) != 10 then
    throw IllegalStateException("native media discovery")
  set.media.foreach(collection =>
    if guard.media(collection).describe.isLeft || guard.media(collection).check.isLeft then
      throw IllegalStateException("native media metadata")
  )
  Logger.root.info("MEDIA_NATIVE_OK eight keyless collections; two optional-key plugins")
