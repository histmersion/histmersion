package com.histmersion
package server

import config.settings.{LayeredSettings, Layers, ReferenceConf}
import domain.kernel.rights.Licence
import domain.media.imports.ImportProvider
import kernel.boundary.json.NewtypeJson.given
import util.database.SharedState
import util.http.Http
import util.nonempty.NonEmptyVector
import util.runtime.Graph
import util.settings.{Page, Reload, Setting, SettingsFile}

import munit.FunSuite
import sttp.tapir.{Codec, CodecFormat, DecodeResult}

final class MediaLicenceReloadingSuite extends FunSuite:
  private def text(written: String): Page.File.Text =
    summon[Codec[String, Page.File.Text, CodecFormat.TextPlain]].decode(written) match
      case DecodeResult.Value(found) => found
      case other                     => fail(other.toString)

  private val reference = """histmersion.media {
    commons.licences = "cc0,public-domain,cc-by,cc-by-sa"
    depicts.licences = "cc0,public-domain,cc-by,cc-by-sa"
    met.licences = "cc0,public-domain"
    cleveland.licences = "cc0,public-domain"
    aic.licences = "cc0,public-domain"
    loc.licences = "public-domain"
    pleiades.licences = "cc0,public-domain,cc-by,cc-by-sa"
    open-context.licences = "cc0,public-domain,cc-by,cc-by-sa"
    smithsonian.licences = "cc0"
    europeana.licences = "cc0,public-domain,cc-by,cc-by-sa"
    collections { licences = "cc0,public-domain,cc-by,cc-by-sa", per-collection {} }
  }"""

  test("a collection's licence allowlist reloads in place, and a malformed one keeps the prior policy"):
    val layers = Layers.of(reference, Layers.UserFile.none, Map.empty).toOption.get
    val written = SharedState(Option.empty[Page.File.Text])
    given Http = TestComposition.offline
    val graph = Graph[Layers, Http^{}](layers, TestComposition.clock)
    val live = Composition.mediaLicenceSettings(graph).toOption.get
    val settings = LayeredSettings(layers, ReferenceConf.of(reference).catalogue, SettingsFile.InMemory(written))
    val reloading = Reloading(graph, settings, Reload.Drain(0L))
    val portal = ImportProvider.of(ImportProvider.Name("zq-portal"))
    assertEquals(live.current.licences(portal), Licence.AllowList("cc0,public-domain,cc-by,cc-by-sa"))
    written.set(Some(text("""histmersion.media.collections.per-collection { "zq-portal" = "cc0,cc-by-nc" }""")))
    assertEquals(
      reloading.reload().result,
      Reload.Result.Published(rebuilt = Vector(Reload.Part("media.licences")), Vector.empty, Vector.empty)
    )
    assertEquals(live.current.licences(portal), Licence.AllowList("cc0,cc-by-nc"))
    val before = live.current
    written.set(Some(text("histmersion.media.met.licences = [1, 2]")))
    assertEquals(
      reloading.reload().result,
      Reload.Result.Refused(
        NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.media")))
      )
    )
    assertEquals(live.current, before)
