package com.histmersion
package server

import config.settings.{LayeredSettings, Layers, ReferenceConf}
import domain.media.figures.FigurePick
import kernel.boundary.json.NewtypeJson.given
import util.database.SharedState
import util.http.Http
import util.nonempty.NonEmptyVector
import util.runtime.Graph
import util.settings.{Page, Reload, Setting, SettingsFile}

import munit.FunSuite
import sttp.tapir.{Codec, CodecFormat, DecodeResult}

final class IllustrationReloadingSuite extends FunSuite:
  private def text(written: String): Page.File.Text =
    summon[Codec[String, Page.File.Text, CodecFormat.TextPlain]].decode(written) match
      case DecodeResult.Value(found) => found
      case other                     => fail(other.toString)

  test("illustration thresholds rebuild together and malformed reloads retain the prior policy"):
    val reference =
      """histmersion.media.illustrations { min-side = 160, min-area = 40000, max-aspect = 4.0, max-refs = 2, early-pages = 6, page-scan-min = 5 }"""
    val layers = Layers.of(reference, Layers.UserFile.none, Map.empty).toOption.get
    val written = SharedState(Option.empty[Page.File.Text])
    given Http = TestComposition.offline
    val graph = Graph[Layers, Http^{}](layers, TestComposition.clock)
    val live = Composition.illustrationSettings(graph).toOption.get
    val settings = LayeredSettings(layers, ReferenceConf.of(reference).catalogue, SettingsFile.InMemory(written))
    val reloading = Reloading(graph, settings, Reload.Drain(0L))
    written.set(
      Some(
        text(
          "histmersion.media.illustrations { min-side = 200, min-area = 50000, max-aspect = 3.0, max-refs = 1, early-pages = 4, page-scan-min = 6 }"
        )
      )
    )
    assertEquals(
      reloading.reload().result,
      Reload.Result.Published(rebuilt = Vector(Reload.Part("media.illustrations")), Vector.empty, Vector.empty)
    )
    assertEquals(
      live.current,
      FigurePick.Rules(
        FigurePick.Pixels(200),
        FigurePick.Area(50000L),
        FigurePick.Ratio(3.0),
        FigurePick.References(1),
        FigurePick.Page(4),
        FigurePick.Count(6)
      )
    )
    val before = live.current
    written.set(Some(text("histmersion.media.illustrations.min-side = broken")))
    assertEquals(
      reloading.reload().result,
      Reload.Result.Refused(
        NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.media.illustrations")))
      )
    )
    assertEquals(live.current, before)
