package com.histmersion
package server

import config.media.{CoverConfig, IllustrationConfig, OpenLibraryConfig}
import config.settings.{LayeredSettings, Layers, ReferenceConf}
import domain.media.assets.Bytes
import domain.media.covers.OpenLibrary
import domain.media.figures.FigurePick
import domain.media.imports.MediaRequests
import kernel.boundary.json.NewtypeJson.given
import util.database.SharedState
import util.http.{Client, Http}
import util.nonempty.NonEmptyVector
import util.runtime.Graph
import util.settings.{Page, Reload, Setting, SettingsFile}

import munit.FunSuite
import sttp.tapir.{Codec, CodecFormat, DecodeResult}

final class OpenLibraryReloadingSuite extends FunSuite:
  test("the server's bundled reference declares cover budgets and the illustration environment overrides"):
    val defaults = Layers.of(LibraryOracleServer.bundled, Layers.UserFile.none, Map.empty).toOption.get
    assertEquals(CoverConfig.settings(defaults.resolved).map(_.thumbnailTimeoutSeconds), Right(Client.Seconds(60L)))
    assertEquals(OpenLibraryConfig.settings(defaults.resolved).map(_.maxRedirects), Right(MediaRequests.Redirects(32)))
    val layers = Layers
      .of(
        LibraryOracleServer.bundled,
        Layers.UserFile.none,
        Map(
          "HISTMERSION_MEDIA_THUMBNAIL_TIMEOUT_SECONDS" -> "12",
          "HISTMERSION_MEDIA_ILLUSTRATIONS_MIN_SIDE" -> "200",
          "HISTMERSION_MEDIA_ILLUSTRATIONS_MIN_AREA" -> "50000",
          "HISTMERSION_MEDIA_ILLUSTRATIONS_MAX_ASPECT" -> "3.0",
          "HISTMERSION_MEDIA_ILLUSTRATIONS_MAX_REFS" -> "1",
          "HISTMERSION_MEDIA_ILLUSTRATIONS_EARLY_PAGES" -> "4",
          "HISTMERSION_MEDIA_ILLUSTRATIONS_PAGE_SCAN_MIN" -> "6"
        )
      )
      .toOption
      .get
    assertEquals(CoverConfig.settings(layers.resolved).map(_.thumbnailTimeoutSeconds), Right(Client.Seconds(12L)))
    assertEquals(
      IllustrationConfig.settings(layers.resolved),
      Right(
        FigurePick.Rules(
          FigurePick.Pixels(200),
          FigurePick.Area(50000L),
          FigurePick.Ratio(3.0),
          FigurePick.References(1),
          FigurePick.Page(4),
          FigurePick.Count(6)
        )
      )
    )

  private def text(written: String): Page.File.Text =
    summon[Codec[String, Page.File.Text, CodecFormat.TextPlain]].decode(written) match
      case DecodeResult.Value(found) => found
      case other                     => fail(other.toString)

  test("Open Library reload publishes endpoints and budgets together and retains the prior policy after refusal"):
    val reference = LibraryOracleServer.bundled
    val layers = Layers.of(reference, Layers.UserFile.none, Map.empty).toOption.get
    val written = SharedState(Option.empty[Page.File.Text])
    given Http = TestComposition.offline
    val graph = Graph[Layers, Http^{}](layers, TestComposition.clock)
    val live = Composition.openLibrarySettings(graph).toOption.get
    val settings = LayeredSettings(layers, ReferenceConf.of(reference).catalogue, SettingsFile.InMemory(written))
    val reloading = Reloading(graph, settings, Reload.Drain(0L))
    written.set(Some(text("""histmersion.media {
      covers { open-library-url = "https://covers.example.test", open-library-page = "https://pages.example.test", size = S, thumb-size = S, request-interval-ms = 10 }
      max-bytes = 5000
      timeout-seconds = 15
      max-retries = 2
      max-retry-after-seconds = 20
      max-redirects = 3
    }""")))
    assertEquals(
      reloading.reload().result,
      Reload.Result.Published(rebuilt = Vector(Reload.Part("media.open-library")), Vector.empty, Vector.empty)
    )
    assertEquals(live.current.maxBytes, Bytes.Limit(5000L))
    assertEquals(
      live.current.remote,
      OpenLibrary.Settings(
        images = OpenLibrary.BaseUrl("https://covers.example.test"),
        pages = OpenLibrary.BaseUrl("https://pages.example.test"),
        size = OpenLibrary.Size("S"),
        thumbSize = OpenLibrary.Size("S")
      )
    )
    assertEquals(
      live.current.requests,
      MediaRequests(
        MediaRequests.Interval(10L),
        Client.Seconds(15L),
        MediaRequests.Attempt(2),
        MediaRequests.Seconds(20L),
        MediaRequests.Redirects(3)
      )
    )
    val before = live.current
    written.set(Some(text("histmersion.media.timeout-seconds = broken")))
    assertEquals(
      reloading.reload().result,
      Reload.Result.Refused(NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.media.covers"))))
    )
    assertEquals(live.current, before)
