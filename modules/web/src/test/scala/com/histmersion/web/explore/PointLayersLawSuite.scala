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
    overlays <- Gen.someOf(PointLayers.Overlay.values.toVector)
    states <- Gen.oneOf(PointLayers.States.values.toVector)
  yield PointLayers(
    hidden = hidden.toSet,
    filters = filters.flatMap((field, word) => PointLayers.Word.read(word).map(field -> _)),
    undated = undated.toSet,
    overlays = overlays.toSet,
    states = states
  )

  test("the boundaries and my notes toggle like the point layers, start off, and count among the layers on"):
    holds(Prop.forAll(state, Gen.oneOf(PointLayers.Overlay.values.toVector)) { (layers, overlay) =>
      val flipped = layers.toggleOverlay(overlay)
      flipped.toggleOverlay(overlay) == layers && flipped.overlaid(overlay) != layers.overlaid(overlay) &&
      flipped.hidden == layers.hidden && flipped.states == layers.states &&
      (flipped.on - layers.on).abs == 1 && flipped.on <= PointLayers.total
    })
    assertEquals(PointLayers.defaults.on, 1)
    assertEquals(PointLayers.total, 6)
    assert(PointLayers.Overlay.values.forall(overlay => !PointLayers.defaults.overlaid(overlay)))

  test("the states the boundaries show read back from their wire word and ask the server for it"):
    PointLayers.States.values.foreach { states =>
      assertEquals(PointLayers.States.read(states.wire), Some(states))
      assertEquals(states.pick.toString, states.wire)
    }
    assertEquals(PointLayers.States.read("sometime"), None)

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
