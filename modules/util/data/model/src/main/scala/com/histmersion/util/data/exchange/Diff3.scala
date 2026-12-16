package com.histmersion
package util.data.exchange

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

final case class Diff3(base: Diff3.Text, left: Diff3.Text, right: Diff3.Text):
  def result: Diff3.Result = Diff3.Text.merged(base = base, left = left, right = right)

object Diff3:
  type Line = Line.T
  object Line extends Newtype[String, Pure]

  enum Hunk derives CanEqual:
    case Agreed(lines: Vector[Line])
    case Conflict(base: Vector[Line], left: Vector[Line], right: Vector[Line])

  final case class Result(hunks: Vector[Hunk]) derives CanEqual:
    def conflicts: Conflicts = Conflicts.of(hunks.count {
      case Hunk.Conflict(_, _, _) => true
      case Hunk.Agreed(_)         => false
    })

    def text: Option[Text] =
      val agreed = hunks.collect { case Hunk.Agreed(lines) => lines }
      Option.when(agreed.size == hunks.size)(Text.joined(agreed.flatten))

    def marked(left: Name, right: Name): Text = Text.marked(hunks, left = left, right = right)

  type Conflicts = Conflicts.T
  object Conflicts extends Newtype[Int, Pure]:
    private[exchange] def of(count: Int): Conflicts = carry(count)

  type Name = Name.T
  object Name extends Newtype[String, Pure]

  type Text = Text.T
  object Text extends Newtype[String, Pure]:
    private[exchange] def read(text: String): Text = carry(text)

    private[exchange] def joined(lines: Vector[Line]): Text =
      carry(lines.map(line => unwrap(lift.carried(line))).mkString("\n"))

    private[exchange] def marked(hunks: Vector[Hunk], left: Name, right: Name): Text =
      joined(hunks.flatMap {
        case Hunk.Agreed(lines)                => lines
        case Hunk.Conflict(base, ours, theirs) =>
          Vector(Line.lift.carried(carry("<<<<<<< " + unwrap(lift.carried(left))))) ++ ours ++
            Vector(Line("||||||| base")) ++ base ++ Vector(Line("=======")) ++ theirs ++
            Vector(Line.lift.carried(carry(">>>>>>> " + unwrap(lift.carried(right)))))
      })

    private[exchange] def merged(base: Text, left: Text, right: Text): Result =
      def lines(text: Text): Vector[String] = unwrap(text).split("\n", -1).toVector
      def lifted(values: Vector[String]): Vector[Line] = values.map(value => Line.lift.carried(carry(value)))
      def agreed(text: Text): Result = Result(Vector(Hunk.Agreed(lifted(lines(text)))))
      if left == right then agreed(left)
      else if left == base then agreed(right)
      else if right == base then agreed(left)
      else
        val original = lines(base)
        val ours = lines(left)
        val theirs = lines(right)
        val a = anchors(base = original, side = ours)
        val b = anchors(base = original, side = theirs)
        val common = original.indices.filter(index => a.contains(index) && b.contains(index)).toVector
        val stops = common.map(index => (index, a(index), b(index))) :+ (original.size, ours.size, theirs.size)
        val output = Vector.newBuilder[Hunk]
        val pending = Vector.newBuilder[String]
        def flush(): Unit =
          val kept = pending.result()
          pending.clear()
          if kept.nonEmpty then output += Hunk.Agreed(lifted(kept))
        var source = 0
        var one = 0
        var other = 0
        stops.foreach { (end, here, there) =>
          val before = original.slice(source, end)
          val first = ours.slice(one, here)
          val second = theirs.slice(other, there)
          if first == before then pending ++= second
          else if second == before || first == second then pending ++= first
          else
            flush()
            output += Hunk.Conflict(base = lifted(before), left = lifted(first), right = lifted(second))
          if end < original.size then pending += original(end)
          source = end + 1
          one = here + 1
          other = there + 1
        }
        flush()
        Result(output.result())

    private def anchors(base: Vector[String], side: Vector[String]): Map[Int, Int] =
      val prefix = base.zip(side).takeWhile((one, other) => one == other).size
      val suffix = base.drop(prefix).reverse.zip(side.drop(prefix).reverse).takeWhile((one, other) => one == other).size
      val before = base.slice(prefix, base.size - suffix)
      val after = side.slice(prefix, side.size - suffix)
      val lengths = Array.ofDim[Int](before.size + 1, after.size + 1)
      var source = before.size - 1
      while source >= 0 do
        var target = after.size - 1
        while target >= 0 do
          lengths(source)(target) =
            if before(source) == after(target) then lengths(source + 1)(target + 1) + 1
            else lengths(source + 1)(target).max(lengths(source)(target + 1))
          target -= 1
        source -= 1
      val found = Map.newBuilder[Int, Int]
      base.indices.take(prefix).foreach(index => found += index -> index)
      (0 until suffix).foreach(index => found += (base.size - suffix + index) -> (side.size - suffix + index))
      source = 0
      var target = 0
      while source < before.size && target < after.size do
        if before(source) == after(target) then
          found += (source + prefix) -> (target + prefix)
          source += 1
          target += 1
        else if lengths(source + 1)(target) >= lengths(source)(target + 1) then source += 1
        else target += 1
      found.result()
