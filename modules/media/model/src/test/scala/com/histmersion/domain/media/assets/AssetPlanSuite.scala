package com.histmersion
package domain.media.assets

import munit.FunSuite

final class AssetPlanSuite extends FunSuite:
  private def bytes(text: String): Bytes = Bytes.from(text.getBytes("UTF-8").toVector)
  private def figure(name: String, content: String): NewFigure =
    NewFigure(Name.safe(name), Mime("image/png"), bytes(content), None, None)

  test("a taken name gets a safe collection label and the first free ordinal"):
    val name = Name.safe("fig3.png")
    assertEquals(Name.text(Name.free(name = name, label = Name.safe("work"), taken = Set(name))), "fig3-work.png")
    assertEquals(
      Name.text(Name.free(name = name, label = Name.safe("work"), taken = Set(name, Name.safe("fig3-work.png")))),
      "fig3-work-2.png"
    )
    assertEquals(
      Name.text(
        Name.free(name = Name.safe("README"), label = Name.safe("my laptop"), taken = Set(Name.safe("README")))
      ),
      "README-my-laptop"
    )

  test("safe names preserve the converter's last-segment rule"):
    Vector("a/b\\c d.png" -> "c-d.png", "--x--" -> "x", "///" -> "image.png", "a_b.é.png" -> "a_b.é.png").foreach {
      (raw, expected) => assertEquals(Name.text(Name.safe(raw)), expected)
    }
    Vector("image.png", "a-b.png", "x_é.JPG").foreach(name =>
      assertEquals(Name.safe(Name.text(Name.safe(name))), Name.safe(name))
    )

  test("SHA-256 uses the original bytes and dedupe keeps the first surviving name and hash"):
    assertEquals(
      Bytes.Digest.text(Bytes.sha256(bytes("abc"))),
      "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
    )
    val first = figure(name = "a.png", content = "first")
    val other = figure(name = "b.png", content = "second")
    assertEquals(
      NewFigure
        .dedupe(
          Vector(first, figure(name = "c.png", content = "first"), figure(name = "a.png", content = "third"), other)
        )
        .map(_.name),
      Vector(first.name, other.name)
    )

  test("reconciliation reserves retained names before matching equal hashes one to one"):
    val a = Name.safe("a.png")
    val b = Name.safe("b.png")
    val c = Name.safe("c.png")
    val d = Name.safe("d.png")
    val hash = Bytes.sha256(bytes("same"))
    val changed = Bytes.sha256(bytes("changed"))
    assertEquals(
      Reconciled.of(existing = Vector(a -> hash, b -> hash, d -> changed), incoming = Vector(a -> changed, c -> hash)),
      Reconciled(Vector(b -> c), Vector(d))
    )
    assertEquals(
      Reconciled.of(existing = Vector(a -> hash), incoming = Vector(b -> hash, c -> hash)),
      Reconciled(Vector(a -> b), Vector.empty)
    )

  test("names use code-point order for case, punctuation, accents and supplementary Unicode"):
    val names = Vector("z", "é", "A", "_", "\uE000", "𐀀", "a")
    assertEquals(Name.ordered(names.flatMap(Name.from)).map(Name.text), Vector("A", "_", "a", "z", "é", "\uE000", "𐀀"))
