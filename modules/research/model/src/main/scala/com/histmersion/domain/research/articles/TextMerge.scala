package com.histmersion
package domain.research.articles

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import scala.annotation.tailrec

final case class TextMerge(base: Article.Body, left: Article.Body, right: Article.Body):
  def result: TextMerge.Result = TextMerge.Text.merged(
    base = TextMerge.Text.lift.carried(base),
    left = TextMerge.Text.lift.carried(left),
    right = TextMerge.Text.lift.carried(right)
  )

object TextMerge:
  type Line = Line.T
  object Line extends Newtype[String, Pure]

  enum Hunk derives CanEqual:
    case Agreed(lines: Vector[Line])
    case Conflict(base: Vector[Line], left: Vector[Line], right: Vector[Line])

  final case class Result(hunks: Vector[Hunk]) derives CanEqual:
    def body: Option[Article.Body] =
      val agreed = hunks.collect { case Hunk.Agreed(lines) => lines }
      Option.when(agreed.size == hunks.size)(Text.joined(agreed.flatten))

  private type Text = Text.T
  private object Text extends Newtype[String, Pure]:
    def joined(lines: Vector[Line]): Article.Body =
      Article.Body.lift.carried(carry(lines.map(line => unwrap(lift.carried(line))).mkString("\n")))

    def merged(base: Text, left: Text, right: Text): Result =
      def lines(values: Vector[String]): Vector[Line] = values.map(value => Line.lift.carried(carry(value)))
      def agreed(text: Text): Result = Result(Vector(Hunk.Agreed(lines(unwrap(text).split("\n", -1).toVector))))
      if left == right then agreed(left)
      else if left == base then agreed(right)
      else if right == base then agreed(left)
      else
        val original = unwrap(base).split("\n", -1).toVector
        val ours = unwrap(left).split("\n", -1).toVector
        val theirs = unwrap(right).split("\n", -1).toVector
        val a = matches(base = original, side = ours)
        val b = matches(base = original, side = theirs)
        val output = Vector.newBuilder[Hunk]
        val pending = Vector.newBuilder[String]
        def flush(): Unit =
          val kept = pending.result()
          pending.clear()
          if kept.nonEmpty then output += Hunk.Agreed(lines(kept))
        def changed(before: Vector[String], one: Vector[String], other: Vector[String]): Unit =
          if one == other || other == before then pending ++= one
          else if one == before then pending ++= other
          else
            flush()
            output += Hunk.Conflict(base = lines(before), left = lines(one), right = lines(other))
        @tailrec def walk(start: Int, here: Int, there: Int): Unit =
          val anchor = (start until original.size).find(index => a.contains(index) && b.contains(index))
          anchor match
            case None => changed(before = original.drop(start), one = ours.drop(here), other = theirs.drop(there))
            case Some(index) =>
              changed(
                before = original.slice(start, index),
                one = ours.slice(here, a(index)),
                other = theirs.slice(there, b(index))
              )
              pending += original(index)
              walk(start = index + 1, here = a(index) + 1, there = b(index) + 1)
        walk(start = 0, here = 0, there = 0)
        flush()
        Result(output.result())

    private def matches(base: Vector[String], side: Vector[String]): Map[Int, Int] =
      val prefix = base.zip(side).takeWhile((one, other) => one == other).size
      val suffix = base.drop(prefix).reverse.zip(side.drop(prefix).reverse).takeWhile((one, other) => one == other).size
      val before = base.slice(prefix, base.size - suffix)
      val after = side.slice(prefix, side.size - suffix)
      val lengths = Array.ofDim[Int](before.size + 1, after.size + 1)
      var i = before.size - 1
      while i >= 0 do
        var j = after.size - 1
        while j >= 0 do
          lengths(i)(j) =
            if before(i) == after(j) then lengths(i + 1)(j + 1) + 1
            else lengths(i + 1)(j).max(lengths(i)(j + 1))
          j -= 1
        i -= 1
      val found = Map.newBuilder[Int, Int]
      (0 until prefix).foreach(index => found += index -> index)
      (0 until suffix).foreach(index => found += (base.size - index - 1) -> (side.size - index - 1))
      var source = 0
      var target = 0
      while source < before.size && target < after.size do
        if before(source) == after(target) then
          found += (source + prefix) -> (target + prefix)
          source += 1
          target += 1
        else if lengths(source + 1)(target) >= lengths(source)(target + 1) then source += 1
        else target += 1
      found.result()
