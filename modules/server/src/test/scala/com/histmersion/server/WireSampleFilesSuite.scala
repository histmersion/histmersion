package com.histmersion
package server

import api.samples.WireSample
import kernel.boundary.text.Show.shown
import util.storage.{Content, Files, Key, Location, Root}

import munit.FunSuite

final class WireSampleFilesSuite extends FunSuite:
  test("the browser tests' wire fixtures are the samples' current JSON"):
    val found = WireSampleFiles.run(WireSampleFiles.repository(Root(".")), write = false)
    assert(
      found.stale.isEmpty && found.extra.isEmpty,
      s"STALE wire samples: ${(found.stale ++ found.extra).map(_.shown).mkString(", ")}; " +
        "run HISTMERSION_UPDATE_WIRE_SAMPLES=1 tools/gen-wire-samples.sh"
    )

  test("a missing, changed or unexported fixture is found, and writing the samples leaves none"):
    val files = Files.inMemory(Location.Scratch)
    val samples = WireSample.all
    assertEquals(WireSampleFiles.compared(files, samples).stale, samples.map(WireSampleFiles.keyOf))
    samples.foreach(sample => files.write(WireSampleFiles.keyOf(sample), Content.utf8(sample.json.shown)).toOption.get)
    assertEquals(WireSampleFiles.compared(files, samples), WireSampleFiles(stale = Vector.empty, extra = Vector.empty))
    val changed = WireSampleFiles.keyOf(samples.head)
    val unexported = WireSampleFiles.keyOf(samples.head).parent / Key("gone.json")
    files.write(changed, Content.utf8("{}\n")).toOption.get
    files.write(unexported, Content.utf8("{}\n")).toOption.get
    assertEquals(
      WireSampleFiles.compared(files, samples),
      WireSampleFiles(stale = Vector(changed), extra = Vector(unexported))
    )
