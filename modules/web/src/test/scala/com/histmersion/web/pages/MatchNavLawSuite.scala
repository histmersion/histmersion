package com.histmersion
package web.pages

import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

import scala.annotation.tailrec

final class MatchNavLawSuite extends FunSuite:
  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(300), property)
    assert(result.passed, result.status.toString)

  @tailrec private def walk(
      current: Option[MatchNav.Index],
      count: MatchNav.Count,
      steps: Int,
      seen: Vector[Int]
  ): Vector[Int] =
    if steps <= 0 then seen
    else
      MatchNav.next(current, count) match
        case Some(next) => walk(Some(next), count, steps - 1, seen :+ next.position)
        case None       => seen

  test("with no match there is nowhere to go"):
    holds(Prop.forAll(Gen.option(Gen.choose(-3, 30))) { current =>
      MatchNav.next(current.map(MatchNav.Index.at), MatchNav.Count.of(0)).isEmpty
    })

  test("from the start, n steps visit every match once, in the page's order, and then begin again"):
    holds(Prop.forAll(Gen.choose(1, 60)) { marks =>
      val count = MatchNav.Count.of(marks)
      walk(None, count, steps = marks, seen = Vector.empty) == (0 until marks).toVector &&
      walk(None, count, steps = marks + 1, seen = Vector.empty).last == 0
    })

  test("every step lands on a match of the page, and a position the page no longer has starts again"):
    holds(Prop.forAll(Gen.choose(1, 60), Gen.choose(-5, 80)) { (marks, at) =>
      val next = MatchNav.next(Some(MatchNav.Index.at(at)), MatchNav.Count.of(marks)).map(_.position)
      next.exists(position => position >= 0 && position < marks) &&
      (at >= 0 && at < marks || next.contains(0))
    })
