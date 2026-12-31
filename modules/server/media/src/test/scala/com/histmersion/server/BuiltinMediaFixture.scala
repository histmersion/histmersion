package com.histmersion
package server

import config.http.HttpConfig
import config.plugins.PluginsConfig
import config.settings.Layers
import domain.kernel.problem.Problems
import domain.kernel.rights.Licence
import domain.media.assets.{Bytes, Mime, NewFigure}
import domain.media.imports.{ImportProvider, PluginRenditions}
import kernel.boundary.http.SecretHeader
import kernel.boundary.text.Show.shown
import plugin.api.Plugin
import util.http.{Header, Http, Response, Status, Url}
import util.identity.Ids
import util.plugins.{Grants, PluginHost, PluginSet, ProviderCalled}
import util.plugins.guard.{Guarded, PluginLog}
import util.process.Processes
import util.runtime.Live
import util.storage.Content

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import hearth.kindlings.optics.syntax.*
import munit.Assertions.*

import java.net.URLDecoder
import java.nio.charset.StandardCharsets.UTF_8
import java.time.Duration
import java.util.Random
import java.util.concurrent.atomic.AtomicReference

import scala.caps.SharedCapability
import scala.io.Source

final class BuiltinMediaFixture(world: MediaStoreContract.Fixture) extends SharedCapability:
  private val inputs = BuiltinMediaFixture.inputs
  private val requests: AtomicReference[Vector[String]] = AtomicReference(Vector.empty)
  private val layers = Layers
    .of(TestDefaults.bundled + BuiltinMediaFixture.settings, Layers.UserFile.none, Map.empty)
    .fold(problems => fail(problems.toString), identity)
  private val agent = HttpConfig.settings(layers.resolved).fold(problems => fail(problems.toString), _.agent.shown)
  private val configuration =
    val read =
      PluginsConfig.of(
        layers.resolved,
        Map(
          "HISTMERSION_PLUGIN_SECRET_ZQMT_SI" -> "si-fixture-key",
          "HISTMERSION_PLUGIN_SECRET_ZQMT_EU" -> "eu-fixture-key"
        )
      )
    new PluginSet.Configuration:
      def order: Either[Problems, Vector[Plugin.Info.Id]] = read.order
      def configured: Vector[Plugin.Info.Id] = read.configured
      def block(plugin: Plugin.Info, loader: ClassLoader): Either[Problems, PluginSet.Block] =
        read.block(plugin, loader)
      def approval(plugin: Plugin.Info, loader: ClassLoader): Either[Problems, Grants.Approval] =
        read.approval(plugin, loader)
      def grants(plugin: Plugin.Info, loader: ClassLoader): Either[Problems, Grants] =
        read
          .grants(plugin, loader)
          .map(grants =>
            grants.modify(_.hosts).using(_ ++ Vector(Url.Host("upload.example"), Url.Host("images.fixture.example")))
          )
  private val wire =
    val seen = requests
    val bodies = inputs
    val userAgent = agent
    Http.scripted { request =>
      val url = request.url.shown
      assertEquals(request.headers, Vector.empty)
      assert(request.hidden.forall(_.name == Header.Name("X-Api-Key")))
      val fixtureKey = if url.contains("api.si.edu") then "si-fixture-key" else "eu-fixture-key"
      request.hidden.foreach(header => assertEquals(SecretHeader.revealed(header.name, header.value).value, fixtureKey))
      val fixtureHeader = if request.hidden.isEmpty then "" else s"  X-Api-Key: $fixtureKey\n"
      val response = BuiltinMediaFixture.answer(url, bodies)
      val _ = seen.updateAndGet(
        _ :+ s"GET $url\n  User-Agent: $userAgent\n$fixtureHeader  -> ${response.status.shown} ${response.body.size} bytes\n"
      )
      Right(response)
    }
  private val guarded = Guarded(Duration.ofSeconds(30L), TestDefaults.clock, ProviderCalled.Journal.none)
  private val loader = getClass.getClassLoader
  private val discovered = guarded.discover(loader)
  private val generation = PluginHost(
    guarded,
    PluginLog(_, PluginBoot.Logged),
    wire,
    Processes.scripted((_, _) => fail("media imports must not run a process")),
    Ids(TestDefaults.clock, Random(223))
  ).generation(
    Guarded.Discovered(loader, discovered.found.filter(_.info.id.plain.startsWith("media-")), discovered.problems),
    configuration,
    PluginSet.empty,
    PluginSet.Rebuild.Everything
  )
  assertEquals(generation.media.size, 10, generation.toString)
  private val thumbnails = new NewFigure.Thumbnails:
    def thumbnail(figure: NewFigure): Either[Problems, NewFigure] = Right(
      NewFigure(
        figure.name,
        Mime("image/jpeg"),
        Bytes.from(Vector[Byte](-1, -40, -1) ++ s"thumb:${figure.name.shown}:330".getBytes(UTF_8).toVector),
        Some(NewFigure.Width(330)),
        Some(NewFigure.Height(247))
      )
    )
  val providers: RegisteredMedia^ = RegisteredMedia(
    Live.fixed(generation),
    configuration,
    loader,
    guarded,
    wire,
    TestDefaults.clock,
    world.store,
    provider => Right(BuiltinMediaFixture.policy(provider)),
    PluginRenditions.Limit(1048576L),
    MediaTrafficFixture.settings,
    MediaTrafficFixture.waiting,
    thumbnails
  )
  def take(): String = requests.getAndSet(Vector.empty).mkString

object BuiltinMediaFixture:
  private def resource(name: String): String =
    val source = Source.fromResource(s"oracle/media/$name")
    try source.mkString
    finally source.close()

  def inputs: Map[String, String] = Vector("builtin-inputs.json", "builtin-generated.json").flatMap { name =>
    readFromString[Json](resource(name)).asObject
      .getOrElse(fail("no builtin inputs"))
      .fields
      .map((key, value) => key -> value.asString.getOrElse(fail(key)))
  }.toMap

  def policy(provider: ImportProvider): Licence.AllowList =
    if Set(
        ImportProvider.Name("met"),
        ImportProvider.Name("cleveland"),
        ImportProvider.Name("aic"),
        ImportProvider.Name("smithsonian")
      )(provider.name)
    then Licence.AllowList("cc0,public-domain")
    else if provider.name == ImportProvider.Name("loc") then Licence.AllowList("public-domain")
    else Licence.AllowList("cc0,public-domain,cc-by,cc-by-sa")

  private def parameter(url: String, key: String): String = url
    .split("[?&]")
    .toVector
    .map(_.split("=", 2).toVector)
    .collectFirst { case Vector(name, value) if name == key => URLDecoder.decode(value, UTF_8) }
    .getOrElse(fail(s"missing $key in $url"))

  def answer(url: String, inputs: Map[String, String]): Response =
    def json(body: String): Response = Response(
      Status(200),
      Vector(Header(Header.Name("content-type"), Header.Value("application/json"))),
      Content.utf8(body)
    )
    def input(name: String): Response = json(inputs.getOrElse(name, fail(s"no builtin input $name")))
    if inputs.contains(url) then json(inputs(url))
    else if url.contains("action=wbgetentities") then
      val ids = parameter(url = url, key = "ids")
      if ids.contains("Q5002") then input("work-images")
      else if ids.contains("Q203729") && !ids.contains("Q132564") then input("wd-depicted-by")
      else input("wbgetentities")
    else if url.contains("list=search") then input("commons-depicts")
    else if url.contains("prop=imageinfo") then
      json(inputs("imageinfo").replace("1280px-", parameter(url = url, key = "iiurlwidth") + "px-"))
    else if url.contains("pleiades.stoa.org") then input("pleiades-place")
    else if url.contains("/v1.1/search?") then input("met-search")
    else if url.contains("collectionapi.metmuseum.org") then
      val id = url.split("/").last
      if !Set("252448", "248284", "252447")(id) then Response(Status(404), Vector.empty, Content.utf8(""))
      else
        val body = inputs("met-object").replace("252448", id)
        json(if id == "248284" then body.replace("\"isPublicDomain\": true", "\"isPublicDomain\": false")
        else if id == "252447" then body.replace("\"excavation\": \"Mycenae\"", "\"excavation\": \"Argos\"")
        else body)
    else if url.contains("openaccess-api.clevelandart.org") then input("cma-search")
    else if url.contains("api.artic.edu") then input("aic-search")
    else if url.contains("www.loc.gov/item/") then input("loc-item")
    else if url.contains("www.loc.gov") then input("loc-search")
    else if url.contains("opencontext.org/media/") then input("oc-media")
    else if url.contains("opencontext.org/query/") then input("oc-search")
    else if url.contains("api.si.edu") then input("si-search")
    else if url.contains("/record/v2/search.json") then input("eu-search")
    else if url.contains("api.europeana.eu/record/v2/") then input("eu-record")
    else
      Response(
        Status(200),
        Vector(Header(Header.Name("content-type"), Header.Value("image/jpeg"))),
        Content.ofVector(Vector[Byte](-1, -40, -1) ++ url.getBytes(UTF_8).toVector)
      )

  private def settings: String = """
    histmersion.media {
      request-interval-ms = 0
      met { request-interval-ms = 0, refusal-backoff-seconds = "" }
      cleveland.request-interval-ms = 0
      aic.request-interval-ms = 0
      loc.request-interval-ms = 0
      pleiades.request-interval-ms = 0
      open-context.request-interval-ms = 0
      smithsonian.request-interval-ms = 0
      europeana.request-interval-ms = 0
    }
    histmersion.plugins.media-smithsonian { enabled = true, api-key = "env:HISTMERSION_PLUGIN_SECRET_ZQMT_SI" }
    histmersion.plugins.media-europeana { enabled = true, api-key = "env:HISTMERSION_PLUGIN_SECRET_ZQMT_EU" }
    """
