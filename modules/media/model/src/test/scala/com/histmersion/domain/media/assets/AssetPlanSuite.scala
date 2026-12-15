package com.histmersion
package domain.media.assets

import domain.kernel.entity.Id
import util.identity.Record

import munit.FunSuite

import java.util.UUID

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

  private def uid(number: Long): Id[Record] = Id.of[Record](UUID(0L, number))
  private def planned(number: Long, source: Long, name: String, content: String): AssetPlan.Figure =
    AssetPlan.Figure(uid = uid(number), source = uid(source), Name.safe(name), Bytes.sha256(bytes(content)))

  test("source folds match equal figure hashes once and retain the local record identity"):
    val local = Vector(
      planned(number = 1L, source = 10L, name = "a.png", content = "same"),
      planned(number = 2L, source = 10L, name = "b.png", content = "same")
    )
    val incoming = Vector(
      planned(number = 3L, source = 20L, name = "c.png", content = "same"),
      planned(number = 4L, source = 20L, name = "d.png", content = "same"),
      planned(number = 5L, source = 20L, name = "e.png", content = "same")
    )
    val result = AssetPlan.reconcile(
      local = local,
      incoming = incoming,
      Vector(AssetPlan.Pair(local = uid(10L), incoming = uid(20L), AssetPlan.Body.Incoming)),
      Name.safe("work")
    )
    assertEquals(result.folded, Map(uid(3L) -> uid(1L), uid(4L) -> uid(2L)))
    assertEquals(result.renamed, Vector.empty)
    assertEquals(result.bodies, Vector.empty)

  test("name collisions reserve prior renamed figures and rewrite only an incoming source body"):
    val local = Vector(planned(number = 1L, source = 10L, name = "a.png", content = "local"))
    val incoming = Vector(
      planned(number = 3L, source = 20L, name = "a-work.png", content = "third"),
      planned(number = 2L, source = 20L, name = "a.png", content = "second")
    )
    val pair = AssetPlan.Pair(local = uid(10L), incoming = uid(20L), AssetPlan.Body.Incoming)
    val result = AssetPlan.reconcile(local = local, incoming = incoming, Vector(pair), Name.safe("work"))
    assertEquals(result.folded, Map.empty)
    assertEquals(
      result.renamed,
      Vector(AssetPlan.Renamed(uid(2L), Name.safe("a-work-2.png")))
    )
    assertEquals(
      result.bodies,
      Vector(AssetPlan.BodyRename(uid(10L), from = Name.safe("a.png"), to = Name.safe("a-work-2.png")))
    )
    val keeping = AssetPlan.reconcile(
      local = local,
      incoming = incoming,
      Vector(AssetPlan.Pair(local = uid(10L), incoming = uid(20L), AssetPlan.Body.Local)),
      Name.safe("work")
    )
    assertEquals(keeping.renamed, result.renamed)
    assertEquals(keeping.bodies, Vector.empty)

  test("known asset identities stay unchanged"):
    val local = Vector(planned(number = 1L, source = 10L, name = "taken.png", content = "local"))
    val incoming = Vector(
      planned(number = 1L, source = 10L, name = "taken.png", content = "updated"),
      planned(number = 2L, source = 20L, name = "taken.png", content = "same")
    )
    val result =
      AssetPlan.reconcile(local = local, incoming = incoming, Vector.empty, Name.safe("work"), Map(uid(2L) -> uid(1L)))
    assertEquals(result, AssetPlan(Map(uid(2L) -> uid(1L)), Vector.empty, Vector.empty))
