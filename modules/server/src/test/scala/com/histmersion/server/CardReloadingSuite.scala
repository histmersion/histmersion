package com.histmersion
package server

import config.media.CardConfig
import config.settings.{LayeredSettings, Layers, ReferenceConf}
import domain.catalogue.places.PictureEquivalentsService
import domain.kernel.paging.Paging
import kernel.boundary.json.NewtypeJson.given
import util.database.SharedState
import util.http.Http
import util.nonempty.NonEmptyVector
import util.runtime.Graph
import util.settings.{Page, Reload, Setting, SettingsFile}

import munit.FunSuite
import sttp.tapir.{Codec, CodecFormat, DecodeResult}

final class CardReloadingSuite extends FunSuite:
  private def text(written: String): Page.File.Text =
    summon[Codec[String, Page.File.Text, CodecFormat.TextPlain]].decode(written) match
      case DecodeResult.Value(found) => found
      case other                     => fail(other.toString)

  test("card distance and budget reload together while an invalid budget preserves the prior projection policy"):
    val reference = "histmersion.media { same-site-km = 3.0, card-pictures = 4 }"
    val layers = Layers.of(reference, Layers.UserFile.none, Map.empty).toOption.get
    val written = SharedState(Option.empty[Page.File.Text])
    given Http = TestComposition.offline
    val graph = Graph[Layers, Http^{}](layers, TestComposition.clock)
    val live = Composition.cardSettings(graph).toOption.get
    val settings = LayeredSettings(layers, ReferenceConf.of(reference).catalogue, SettingsFile.InMemory(written))
    val reloading = Reloading(graph, settings, Reload.Drain(0L))
    written.set(Some(text("histmersion.media { same-site-km = 1.5, card-pictures = 8 }")))
    assertEquals(
      reloading.reload().result,
      Reload.Result.Published(rebuilt = Vector(Reload.Part("media.cards")), Vector.empty, Vector.empty)
    )
    assertEquals(live.current, CardConfig(PictureEquivalentsService.Kilometres(1.5), Paging.Size(8)))
    val before = live.current
    written.set(Some(text("histmersion.media.card-pictures = 0")))
    assertEquals(
      reloading.reload().result,
      Reload.Result.Refused(
        NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.media.card-pictures")))
      )
    )
    assertEquals(live.current, before)
