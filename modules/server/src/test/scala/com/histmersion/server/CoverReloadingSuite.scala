package com.histmersion
package server

import config.settings.{LayeredSettings, Layers, ReferenceConf}
import domain.media.assets.{Bytes, Iiif}
import kernel.boundary.json.NewtypeJson.given
import util.database.SharedState
import util.http.{Client, Http}
import util.nonempty.NonEmptyVector
import util.runtime.Graph
import util.settings.{Page, Reload, Setting, SettingsFile}

import munit.FunSuite
import sttp.tapir.{Codec, CodecFormat, DecodeResult}

final class CoverReloadingSuite extends FunSuite:
  private def text(written: String): Page.File.Text =
    summon[Codec[String, Page.File.Text, CodecFormat.TextPlain]].decode(written) match
      case DecodeResult.Value(found) => found
      case other                     => fail(other.toString)

  test("cover budgets rebuild together and a refused reload retains the complete prior settings"):
    val reference = """histmersion.media { max-bytes = 8000000, thumb-px = 330, thumbnail-timeout-seconds = 60 }"""
    val layers = Layers.of(reference, Layers.UserFile.none, Map.empty).toOption.get
    val written = SharedState(Option.empty[Page.File.Text])
    given Http = TestComposition.offline
    val graph = Graph[Layers, Http^{}](layers, TestComposition.clock)
    val live = Composition.coverSettings(graph).toOption.get
    val settings = LayeredSettings(layers, ReferenceConf.of(reference).catalogue, SettingsFile.InMemory(written))
    val reloading = Reloading(graph, settings, Reload.Drain(0L))
    written.set(Some(text("histmersion.media { max-bytes = 4096, thumb-px = 16, thumbnail-timeout-seconds = 7 }")))
    assertEquals(
      reloading.reload().result,
      Reload.Result.Published(rebuilt = Vector(Reload.Part("media.cover-upload")), Vector.empty, Vector.empty)
    )
    assertEquals(live.current.maxBytes, Bytes.Limit(4096L))
    assertEquals(live.current.thumbPx, Iiif.Dimension(16))
    assertEquals(live.current.thumbnailTimeoutSeconds, Client.Seconds(7L))
    val before = live.current
    written.set(Some(text("histmersion.media { max-bytes = 1, thumb-px = 0, thumbnail-timeout-seconds = 9 }")))
    assertEquals(
      reloading.reload().result,
      Reload.Result.Refused(NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.media"))))
    )
    assertEquals(live.current, before)
