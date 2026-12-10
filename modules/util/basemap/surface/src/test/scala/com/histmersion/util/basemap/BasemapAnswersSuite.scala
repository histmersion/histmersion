package com.histmersion.util.basemap

import com.histmersion.kernel.boundary.text.Show.shown
import com.histmersion.util.http.Url
import munit.FunSuite

final class BasemapAnswersSuite extends FunSuite:
  test("every basemap refusal keeps its own wire group and case") {
    val problems: Vector[(Basemap.Problem, String)] = Vector(
      Basemap.Problem.UnknownLayer(Basemap.Layer.Wire("unknown"), Vector(Basemap.Layer.Vector.wire)) -> "UnknownLayer",
      Basemap.Problem
        .Undownloaded(Basemap.Layer.Vector.title, Basemap.Text("histmersion basemap fetch")) -> "Undownloaded",
      Basemap.Problem.Cancelled(Basemap.Layer.Vector.wire) -> "Cancelled",
      Basemap.Problem.Offline(Basemap.Layer.Vector.wire) -> "Offline",
      Basemap.Problem.Busy(Basemap.Text("fetching")) -> "Busy",
      Basemap.Problem.MissingSource(Basemap.Layer.Vector.wire) -> "MissingSource",
      Basemap.Problem.FetchRefused(Url("https://provider.test/vector"), Basemap.Text("vector")) -> "FetchRefused",
      Basemap.Problem.FetchFailed(
        Url("https://provider.test/vector"),
        Basemap.Text("vector"),
        Basemap.Text("unreachable")
      ) -> "FetchFailed",
      Basemap.Problem.UnreadablePath(Basemap.Text("bbox"), Basemap.Text("invalid bounds")) -> "UnreadablePath"
    )
    problems.foreach { (problem, expected) =>
      val answer = BasemapAnswers.wire(problem)
      assertEquals(answer.group.shown, "basemap")
      assertEquals(answer.`case`.shown, expected)
      assert(answer.text.shown.nonEmpty)
    }
  }

  test("network refusals do not expose source credentials, cache paths or exception text") {
    val refused = Basemap.Problem.FetchFailed(
      Url("https://user:secret@provider.test/vector"),
      Basemap.Text("/private/cache/vector.pmtiles"),
      Basemap.Text("failure opening /private/cache/vector.pmtiles")
    )
    val text = BasemapAnswers.wire(refused).text.shown
    assert(!text.contains("secret"), text)
    assert(!text.contains("/private"), text)
    assert(!text.contains("failure opening"), text)
  }
