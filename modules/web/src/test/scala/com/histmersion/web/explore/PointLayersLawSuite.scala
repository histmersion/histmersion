package com.histmersion
package web.explore

import web.kernel.map.JsValue
import web.kernel.route.Hashed
import web.windows.{UiState, WindowKey}

import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

final class PointLayersLawSuite extends FunSuite:
  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(300), property)
    assert(result.passed, result.status.toString)

  private val state = for
    hidden <- Gen.someOf(PointLayers.Kind.values.toVector)
    filters <- Gen.mapOf(
      Gen.zip(Gen.oneOf(PointLayers.Field.values.toVector), Gen.oneOf("photo", "paper", "café & 海", "a=b,c"))
    )
    undated <- Gen.someOf(PointLayers.Kind.values.toVector.filter(_.undatable))
  yield PointLayers(
    hidden = hidden.toSet,
    filters = filters.flatMap((field, word) => PointLayers.Word.read(word).map(field -> _)),
    undated = undated.toSet
  )

  test("layer preferences round-trip through the address, with deterministic writing"):
    holds(Prop.forAll(state) { layers =>
      val entries = PointLayers.entries(layers)
      val read = PointLayers.read(Hashed.entries(Hashed.fragment(entries)))
      read == layers && PointLayers.entries(read) == entries
    })

  test("toggling twice is the identity and never changes another layer or its filters"):
    holds(Prop.forAll(state, Gen.oneOf(PointLayers.Kind.values.toVector)) { (layers, kind) =>
      layers.toggle(kind).toggle(kind) == layers && layers.toggle(kind).filters == layers.filters &&
      PointLayers.Kind.values
        .filter(_ != kind)
        .forall(other => layers.visible(other) == layers.toggle(kind).visible(other))
    })

  test("defaults write no entries, malformed toggles and blank filters are discarded"):
    assertEquals(PointLayers.entries(PointLayers.defaults), Vector.empty)
    assertEquals(
      PointLayers.read(Hashed.entries("#layer.sites=maybe&layer.siteType=%20&layer.mystery=shown")),
      PointLayers.defaults
    )

  test("a layer's filters leave the other layers alone and accept only matching properties"):
    val chosen = PointLayers.defaults
      .toggle(PointLayers.Kind.Events)
      .selecting(PointLayers.Field.EventTier, Some(PointLayers.Word("attested")))
    assert(chosen.accepts(PointLayers.Kind.Findings, JsValue.Record(Map.empty)))
    assert(chosen.accepts(PointLayers.Kind.Events, JsValue.record("tier" -> JsValue.Text("attested"))))
    assert(!chosen.accepts(PointLayers.Kind.Events, JsValue.record("tier" -> JsValue.Text("catalogue"))))
    assert(!chosen.accepts(PointLayers.Kind.Sites, JsValue.Record(Map.empty)))

  test("window and map changes preserve layers, layer changes preserve windows and camera"):
    holds(Prop.forAll(state) { layers =>
      val original = UiState.none.showing(Vector(WindowKey.About)).layered(_ => layers)
      val changed = original.mapped(_.moving(MapMotion.Never)).showing(Vector(WindowKey.Jobs))
      changed.layers == layers && original.layered(_.toggle(PointLayers.Kind.Sites)).map == original.map &&
      original.layered(_.toggle(PointLayers.Kind.Sites)).open == original.open &&
      summon[Hashed[UiState]].state(summon[Hashed[UiState]].entries(original)) == original
    })
