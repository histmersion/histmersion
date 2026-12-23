package com.histmersion
package plugins.media

import plugin.api.{Json, Plugin, Settings}
import plugin.testkit.{HttpMode, PluginHarness}
import util.http.{Response, Status, Url}
import util.plugins.{CopyLimit, HostLicences}
import util.storage.{Content, Root}

import org.ekrich.config.ConfigFactory

import java.time.{Clock, Duration, Instant, ZoneOffset}

import scala.io.Source

final class MediaKit(loader: ClassLoader):
  def run[A](id: String, mode: HttpMode = HttpMode.offline, block: String = "", host: String = "")(
      use: PluginHarness => A
  ) =
    val unpaced = """histmersion.media {
      request-interval-ms = 0
      met.request-interval-ms = 0
      cleveland.request-interval-ms = 0
      aic.request-interval-ms = 0
      loc.request-interval-ms = 0
      pleiades.request-interval-ms = 0
      open-context.request-interval-ms = 0
      smithsonian.request-interval-ms = 0
      europeana.request-interval-ms = 0
    }
    """
    PluginHarness.run(
      Plugin.Info.Id.of("media-" + id),
      PluginHarness.Block.lift.carried(Settings.Text.of(block)),
      mode,
      PluginHarness.Site(
        Map("HISTMERSION_PLUGIN_SECRET_MEDIA_FIXTURE_KEY" -> "fixture-media-key"),
        Clock.fixed(Instant.parse("2026-12-14T06:00:00Z"), ZoneOffset.UTC),
        Duration.ofSeconds(30),
        loader,
        PluginHarness.Host.of(unpaced + host),
        CopyLimit(1048576L)
      )
    )(use)

  def text(name: String): String =
    val source = Source.fromResource(s"media/$name", loader)
    try source.mkString
    finally source.close()

  def json(name: String): Json = Json.parse(text(name + ".json")).toOption.get

  def conf(id: String): MediaSettings =
    val root = ConfigFactory.parseResources(loader, s"META-INF/histmersion/plugins/media-$id.conf").resolve()
    val provider = if id == "opencontext" then "open-context" else id
    val c = root.getConfig("media." + provider)
    def number(key: String) = Settings.Number.of(c.getLong(key))
    def items(key: String) = if c.hasPath(key) then
      c.getString(key).split(",").toVector.filter(_.nonEmpty).map(Settings.Text.of)
    else Vector.empty
    MediaSettings(
      enabled = Settings.Flag.of(c.getBoolean("enabled")),
      api = Settings.Text.of(c.getString("api-url")),
      images = Settings.Text.of(c.getString("image-url")),
      page = Settings.Text.of(c.getString("page-url")),
      licenceUrl = Settings.Text.of(root.getString(if root.hasPath("licence-url") then "licence-url" else "cc0-url")),
      candidates = number("candidates"),
      perPlace = number("per-place"),
      interval = number("request-interval-ms"),
      display = number("display-px"),
      thumb = Settings.Number.of(root.getLong("media.thumb-px")),
      maxYear = number("max-year"),
      backoff = items("refusal-backoff-seconds").map(n => Settings.Number.of(n.plain.toLong * 1000)),
      excludedProviders = items("exclude-providers"),
      excludedDataProviders = items("exclude-data-providers"),
      excludedTypes = items("exclude-types"),
      key = None,
      keyHost = Option.when(root.hasPath("key-host"))(Settings.Text.of(root.getString("key-host")))
    )

  def licences: HostLicences = HostLicences()

  def response(name: String): Response = Response(Status(200), Vector.empty, Content.utf8(text(name + ".json")))
  def stub(url: String, name: String): HttpMode =
    HttpMode.Stub(Map(Url.lift.carried(Settings.Text.of(url)) -> response(name)))
  def replay(id: String): HttpMode = HttpMode.Replay(MediaKit.Directory.root(id))

object MediaKit:
  type Directory = Directory.T
  object Directory extends Plugin.Value[String]:
    def root(name: String): Root = Root.lift.carried(of(s"src/test/recordings/$name"))
