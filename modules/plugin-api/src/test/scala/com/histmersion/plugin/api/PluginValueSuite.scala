package com.histmersion
package plugin.api

import munit.FunSuite

final class PluginValueSuite extends FunSuite:
  test("a value a plugin computes is wrapped as it is and handed back unchanged"):
    val computed = Vector("zq", "probe").mkString("-")
    assertEquals(Log.Line.of(computed).plain, "zq-probe")
    assertEquals(Log.Line.of(computed), Log.Line("zq-probe"))
    assertEquals(Settings.Number.of(-3L).plain, -3L)
    assertEquals(Http.Answer.Status.of(404).plain, 404)
    assertEquals(Http.Answer.Body.of(IArray[Byte](1, 2)).plain.toVector, Vector[Byte](1, 2))

  test("nothing is judged on the way in: an empty or odd value is the host's to refuse"):
    assertEquals(Plugin.Info.Id.of("").plain, "")
    assertEquals(Http.Url.of("not a url").plain, "not a url")

  test("the reviewed facade preserves value names, ordering and host conversions"):
    assertEquals(Log.Line.typeName.text, "Line")
    assertEquals(Vector(Log.Line("b"), Log.Line("a")).sorted[Log.Line].map(_.plain), Vector("a", "b"))
    assertEquals(Log.Line.lift.carried(Settings.Text("message")).plain, "message")
