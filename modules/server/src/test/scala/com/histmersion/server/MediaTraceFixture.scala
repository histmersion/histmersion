package com.histmersion
package server

import config.http.HttpConfig
import config.plugins.PluginsConfig
import config.settings.Layers
import domain.kernel.rights.Licence
import domain.media.assets.NewFigure
import domain.media.imports.PluginRenditions
import fixtures.mediatrace.MediaTrace
import kernel.boundary.text.Show.shown
import plugin.api.Plugin
import util.http.{Header, Http, Response, Status}
import util.identity.Ids
import util.plugins.{PluginHost, PluginSet, ProviderCalled}
import util.plugins.guard.{Guarded, PluginLog}
import util.process.Processes
import util.runtime.Live
import util.storage.Content

import munit.Assertions.*

import java.nio.charset.StandardCharsets.UTF_8
import java.time.Duration
import java.util.Random
import java.util.concurrent.atomic.AtomicReference

import scala.caps.SharedCapability
import scala.io.Source

final class MediaTraceFixture(world: MediaStoreContract.Fixture, thumbnails: NewFigure.Thumbnails^)
    extends SharedCapability:
  private val requests = AtomicReference(Vector.empty[String])
  private val layers = Layers
    .of(
      LibraryOracleServer.bundled + "\nhistmersion.plugins.zq-own.enabled = true\n",
      Layers.UserFile.none,
      Map.empty
    )
    .fold(problems => fail(problems.toString), identity)
  private val agent = HttpConfig.settings(layers.resolved).fold(problems => fail(problems.toString), _.agent.shown)
  private val wire =
    val seen = requests
    val userAgent = agent
    Http.scripted { request =>
      assertEquals(request.headers, Vector.empty)
      assertEquals(request.hidden, Vector.empty)
      val url = request.url.shown
      val metadata = url == "https://zq-own.example/batch" || url.startsWith("https://zq-search.example/q?label=")
      val body =
        if metadata then Content.utf8("{\"ok\":true}")
        else Content.ofVector(Vector[Byte](-1, -40, -1) ++ url.getBytes(UTF_8).toVector)
      val _ = seen.updateAndGet(_ :+ s"GET $url\n  User-Agent: $userAgent\n  -> 200 ${body.size} bytes\n")
      Right(
        Response(
          Status(200),
          Vector(
            Header(
              Header.Name("content-type"),
              if metadata then Header.Value("application/json") else Header.Value("image/jpeg")
            )
          ),
          body
        )
      )
    }
  private val guarded = Guarded(Duration.ofSeconds(5L), TestComposition.clock, ProviderCalled.Journal.none)
  private val configuration = PluginsConfig.of(layers.resolved, Map.empty)
  private val generation = PluginHost(
    guarded,
    PluginLog(_, PluginBoot.Logged),
    wire,
    Processes.scripted((_, _) => fail("the trace fixture does not run processes")),
    Ids(TestComposition.clock, Random(227))
  ).generation(
    Guarded.Discovered(
      getClass.getClassLoader,
      Vector(
        Guarded
          .Found(MediaTrace(), Plugin.Info(Plugin.Info.Id("zq-own"), Plugin.Info.Version("0.1.0"), Plugin.Spi.current))
      ),
      Vector.empty
    ),
    configuration,
    PluginSet.empty,
    PluginSet.Rebuild.Everything
  )
  assertEquals(generation.status(Plugin.Info.Id("zq-own")), Some(PluginSet.Status.Registered))
  val providers: RegisteredMedia^ = RegisteredMedia(
    Live.fixed(generation),
    configuration,
    getClass.getClassLoader,
    guarded,
    wire,
    TestComposition.clock,
    world.store,
    _ => Right(Licence.AllowList("cc0,public-domain,cc-by,cc-by-sa")),
    PluginRenditions.Limit(1024L),
    MediaTrafficFixture.settings,
    MediaTrafficFixture.waiting,
    thumbnails
  )
  def take(): String = requests.getAndSet(Vector.empty).mkString

object MediaTraceFixture:
  def section(heading: String): String =
    val source = Source.fromResource("oracle/media/imports.txt")
    val body = try source.mkString
    finally source.close()
    body.split("(?m)^## ").find(_.startsWith(heading + "\n")).getOrElse(fail(s"missing original section $heading"))

  def trace(heading: String): String =
    val original = section(heading)
    original.drop(original.indexOf('\n') + 1).take(original.indexOf("report: ") - original.indexOf('\n') - 1)
