package com.histmersion
package web.windows

import api.library.Citekey
import api.research.articles.Slug
import web.explore.{MapPrefs, MapPrefsLawSuite}
import web.kernel.route.Hashed

import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

final class UiStateLawSuite extends FunSuite:
  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(300), property)
    assert(result.passed, result.status.toString)

  private val hashed = summon[Hashed[UiState]]

  private val key: Gen[WindowKey] = Gen.oneOf(
    WindowKey.About,
    WindowKey.Jobs,
    WindowKey.Merge,
    WindowKey.Source(Citekey("smith2001")),
    WindowKey.Article(Slug("a b&c")),
    WindowKey.Graph(Citekey("x:y"))
  )

  private val state: Gen[UiState] =
    Gen.zip(Gen.listOf(key), MapPrefsLawSuite.prefs).map((keys, prefs) => UiState(keys.toVector, prefs))

  test("the open windows read back from the address, in order, each once"):
    holds(Prop.forAll(state) { state =>
      val fragment = Hashed.fragment(hashed.entries(state))
      hashed.state(Hashed.entries(fragment)) == state.showing(state.open)
    })

  test("entries that name no window, and other keys, are dropped"):
    assertEquals(
      hashed.state(Hashed.entries("#open=about&open=nothing&tag=x&open=source%3Asmith2001&open=about")),
      UiState(Vector(WindowKey.About, WindowKey.Source(Citekey("smith2001"))), MapPrefs.none)
    )
