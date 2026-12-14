package com.histmersion
package domain.media.figures

import domain.media.assets.Name
import kernel.Newtype

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

final class FigurePickSuite extends FunSuite:
  private object Label extends Newtype[String, Pure]:
    def name(text: String): Name = Name.lift.carried(carry(text))
  private def rules = FigurePick.Rules(
    FigurePick.Pixels(160),
    FigurePick.Area(40000L),
    FigurePick.Ratio(4.0),
    FigurePick.References(2),
    FigurePick.Page(6),
    FigurePick.Count(5)
  )

  private def figure(name: String): FigurePick = figure(name, width = 400, height = 300)

  private def figure(name: String, width: Int, height: Int): FigurePick =
    FigurePick(
      Label.name(name),
      width = Some(FigurePick.Pixels.of(width)),
      height = Some(FigurePick.Pixels.of(height)),
      FigurePick.References(1),
      None
    )

  test("reject missing dimensions, strips, small sides and small areas in master precedence"):
    val cases = Vector(
      figure("missing.png").modify(_.width).setTo(None) -> FigurePick.Rejection.NoSize,
      figure("zero.png", width = 0, height = 300) -> FigurePick.Rejection.NoSize,
      figure("strip.png", width = 1000, height = 100) -> FigurePick.Rejection.Strip,
      figure("side.png", width = 159, height = 400) -> FigurePick.Rejection.Small,
      figure("area.png", width = 160, height = 249) -> FigurePick.Rejection.Small,
      figure("repeat.png").modify(_.refs).setTo(FigurePick.References(3)) -> FigurePick.Rejection.Repeated
    )
    cases.foreach((candidate, why) => assertEquals(candidate.rejection(rules, Set.empty), Some(why)))
    assertEquals(figure("border.png", width = 160, height = 250).rejection(rules, Set.empty), None)

  test("page names retain their early-page boost and sequence names use text position"):
    assertEquals(figure("fig-6-0.png").score(rules), FigurePick.Score(120000.0))
    assertEquals(figure("fig-7-0.png").score(rules), FigurePick.Score(60000.0))
    assertEquals(figure("fig-7-0-4.png").score(rules), FigurePick.Score(60000.0))
    assertEquals(figure("image_12.png").score(rules), FigurePick.Score(120000.0))
    assertEquals(
      figure("image_12.png").modify(_.firstAt).setTo(Some(FigurePick.Position(0.5))).score(rules),
      FigurePick.Score(60000.0)
    )

  test("reference counts and first positions match only master's assets links"):
    val candidates = Vector(figure("one.png"), figure("two.png"), figure("absent.png"))
    val body = FigurePick.Text("assets/one.png assets/two.png assets/one.png figures/two.png")
    val referenced = FigurePick.Text.referenced(body, candidates)
    assertEquals(referenced.map(_.refs), Vector(2, 1, 0).map(FigurePick.References.of))
    assertEquals(referenced.map(_.firstAt), Vector(Some(FigurePick.Position(0)), Some(FigurePick.Position(0.25)), None))
    assertEquals(FigurePick.Text.referenced(FigurePick.Text(""), candidates).map(_.firstAt), Vector(None, None, None))

  test("page scan clustering respects portrait ratios, tolerance and the minimum count"):
    val scans = (1 to 5).map(i => figure(s"fig-$i-0.png", width = 1000 + i, height = 1400 + i)).toVector
    val landscape = figure("landscape.png", width = 1000, height = 800)
    val found = FigurePick.pageScanSizes(scans :+ landscape, rules)
    assertEquals(found.size, 5)
    assertEquals(FigurePick.choose(scans :+ landscape, rules), Some(landscape))
    assertEquals(FigurePick.pageScanSizes(scans.take(4), rules), Set.empty)
    val outside = figure("outside.png", width = 1030, height = 1440)
    assert(
      !FigurePick.pageScanSizes(scans :+ outside, rules).contains((FigurePick.Pixels(1030), FigurePick.Pixels(1440)))
    )

  test("page scan minimum never turns a single portrait into a scan"):
    val configured = rules.modify(_.pageScanMin).setTo(FigurePick.Count(1))
    assertEquals(
      FigurePick.pageScanSizes(Vector(figure("portrait.png", width = 300, height = 400)), configured),
      Set.empty
    )

  test("rank by weighted area before page order, first reference and code-point name"):
    val early = figure("fig-1-0.png")
    val late = figure("fig-8-0.png", width = 500, height = 400)
    assertEquals(FigurePick.choose(Vector(late, early), rules), Some(early))
    val second = figure("image_2.png")
    val tenth = figure("image_10.png")
    assertEquals(FigurePick.choose(Vector(tenth, second), rules), Some(second))
    val first = figure("alpha.png").modify(_.firstAt).setTo(Some(FigurePick.Position(0.1)))
    val later = figure("beta.png").modify(_.firstAt).setTo(Some(FigurePick.Position(0.2)))
    assertEquals(FigurePick.choose(Vector(later, first), rules), Some(first))
    val bmp = figure("\ue000.png")
    val supplementary = figure("\ud800\udc00.png")
    assertEquals(FigurePick.choose(Vector(supplementary, bmp), rules), Some(bmp))
    assertEquals(FigurePick.choose(Vector(bmp, supplementary), rules), Some(bmp))

  test("empty and fully rejected sets have no illustration"):
    assertEquals(FigurePick.choose(Vector.empty, rules), None)
    assertEquals(FigurePick.choose(Vector(figure("small.png", width = 1, height = 1)), rules), None)

  test("rule changes control selection without changing stored figures"):
    val small = figure("small.png", width = 100, height = 100)
    val permissive =
      rules.modify(_.minSide).setTo(FigurePick.Pixels(100)).modify(_.minArea).setTo(FigurePick.Area(10000L))
    assertEquals(FigurePick.choose(Vector(small), rules), None)
    assertEquals(FigurePick.choose(Vector(small), permissive), Some(small))
