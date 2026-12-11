package com.histmersion
package domain.catalogue.events

import domain.catalogue.places.Place
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import scala.collection.mutable.ArrayBuffer
import scala.math.hypot

private[events] object OutlineSimplification:
  final private case class Segment(ring: Segment.Ring, index: Segment.Index, a: Place.Point, b: Place.Point)

  private object Segment:
    type Ring = Ring.T
    object Ring extends Newtype[Int, Pure]:
      private[OutlineSimplification] def at(index: Int): Ring = carry(index)
    type Index = Index.T
    object Index extends Newtype[Int, Pure]:
      private[OutlineSimplification] def at(index: Int): Index = carry(index)
      private[OutlineSimplification] def rawOf(index: Index): Int = unwrap(index)

  def indices(shape: Event.Geometry.Shape, tolerance: EventService.GeoTolerance): Vector[Vector[Vector[Int]]] =
    val rings = shape.areas.flatten
    val original = rings.zipWithIndex.flatMap { (ring, id) =>
      ring.sliding(2).zipWithIndex.collect { case (Vector(a, b), index) =>
        Segment(ring = Segment.Ring.at(id), index = Segment.Index.at(index), a = a, b = b)
      }
    }
    val remaining = ArrayBuffer.from(original)
    val output = ArrayBuffer.empty[Segment]
    val result = rings.zipWithIndex.map { (ring, id) =>
      val kept = ArrayBuffer.empty[Int]

      def flattenable(first: Int, last: Int): Boolean =
        val section = ring.slice(first, last + 1)
        val proposed =
          Segment(ring = Segment.Ring.at(id), index = Segment.Index.at(first), a = ring(first), b = ring(last))
        val inputCrosses = remaining.exists(segment =>
          !(segment.ring == Segment.Ring.at(id) && Segment.Index.rawOf(segment.index) >= first && Segment.Index.rawOf(
            segment.index
          ) < last) && intersects(first = proposed, second = segment)
        )
        val outputCrosses = output.exists(segment => intersects(first = proposed, second = segment))
        !inputCrosses && !outputCrosses && !jumps(section, rings.zipWithIndex.filter(_._2 != id).map(_._1))

      def append(first: Int, last: Int): Unit =
        kept += first
        remaining.filterInPlace(segment =>
          !(segment.ring == Segment.Ring.at(id) && Segment.Index.rawOf(segment.index) >= first && Segment.Index.rawOf(
            segment.index
          ) < last)
        )
        output += Segment(ring = Segment.Ring.at(id), index = Segment.Index.at(first), a = ring(first), b = ring(last))

      def simplify(first: Int, last: Int, depth: Int): Unit =
        if last == first + 1 then append(first = first, last = last)
        else
          val furthest =
            (first + 1 until last).maxBy(index => distance(point = ring(index), a = ring(first), b = ring(last)))
          val error = distance(point = ring(furthest), a = ring(first), b = ring(last))
          val enoughPoints = kept.size + 1 >= 4 || depth + 1 >= 4
          if enoughPoints && error <= EventService.GeoTolerance.rawOf(tolerance) && flattenable(
              first = first,
              last = last
            )
          then append(first = first, last = last)
          else
            simplify(first = first, last = furthest, depth = depth + 1)
            simplify(first = furthest, last = last, depth = depth + 1)

      if ring.nonEmpty then
        simplify(first = 0, last = ring.size - 1, depth = 1)
        kept += ring.size - 1
      val closed = kept.toVector
      if closed.size > 4 then
        val before = closed(closed.size - 2)
        val after = closed(1)
        val proposed =
          Segment(ring = Segment.Ring.at(id), index = Segment.Index.at(before), a = ring(before), b = ring(after))
        val others = output.filterNot(segment =>
          segment.ring == Segment.Ring.at(id) && (same(a = segment.a, b = ring(0)) || same(a = segment.b, b = ring(0)))
        )
        val section = Vector(ring(before), ring(0), ring(after))
        val canRemove =
          distance(point = ring(0), a = ring(before), b = ring(after)) <= EventService.GeoTolerance.rawOf(tolerance) &&
            !remaining.exists(segment => intersects(first = proposed, second = segment)) && !others.exists(segment =>
              intersects(first = proposed, second = segment)
            ) &&
            !jumps(section, rings.zipWithIndex.filter(_._2 != id).map(_._1))
        if canRemove then
          output.filterInPlace(segment =>
            !(segment.ring == Segment.Ring
              .at(id) && (same(a = segment.a, b = ring(0)) || same(a = segment.b, b = ring(0))))
          )
          output += proposed
          before +: closed.tail.init
        else closed
      else closed
    }
    var offset = 0
    shape.areas.map { area =>
      val selected = result.slice(offset, offset + area.size)
      offset += area.size
      selected
    }

  private def same(a: Place.Point, b: Place.Point): Boolean = a.lat == b.lat && a.lon == b.lon

  private def xy(point: Place.Point): (Double, Double) =
    (Place.Lon.rawOf(point.lon), Place.Lat.rawOf(point.lat))

  private def distance(point: Place.Point, a: Place.Point, b: Place.Point): Double =
    val (x, y) = xy(point)
    val (ax, ay) = xy(a)
    val (bx, by) = xy(b)
    val dx = bx - ax
    val dy = by - ay
    val length = dx * dx + dy * dy
    val t = if length == 0.0 then 0.0 else (((x - ax) * dx + (y - ay) * dy) / length).max(0.0).min(1.0)
    hypot(x - (ax + t * dx), y - (ay + t * dy))

  private def orientation(a: Place.Point, b: Place.Point, c: Place.Point): Double =
    val (ax, ay) = xy(a)
    val (bx, by) = xy(b)
    val (cx, cy) = xy(c)
    (bx - ax) * (cy - ay) - (by - ay) * (cx - ax)

  private def contains(a: Place.Point, b: Place.Point, point: Place.Point): Boolean =
    val (ax, ay) = xy(a)
    val (bx, by) = xy(b)
    val (x, y) = xy(point)
    orientation(a = a, b = b, c = point) == 0.0 && x >= ax.min(bx) && x <= ax.max(bx) && y >= ay.min(by) && y <= ay.max(
      by
    )

  private def interior(a: Place.Point, b: Place.Point, point: Place.Point): Boolean =
    !same(a = point, b = a) && !same(a = point, b = b) && contains(a = a, b = b, point = point)

  private def intersects(first: Segment, second: Segment): Boolean =
    val a = first.a
    val b = first.b
    val c = second.a
    val d = second.b
    val abC = orientation(a = a, b = b, c = c)
    val abD = orientation(a = a, b = b, c = d)
    val cdA = orientation(a = c, b = d, c = a)
    val cdB = orientation(a = c, b = d, c = b)
    val crosses = ((abC > 0.0 && abD < 0.0) || (abC < 0.0 && abD > 0.0)) &&
      ((cdA > 0.0 && cdB < 0.0) || (cdA < 0.0 && cdB > 0.0))
    crosses || interior(a = a, b = b, point = c) || interior(a = a, b = b, point = d) || interior(
      a = c,
      b = d,
      point = a
    ) || interior(a = c, b = d, point = b) ||
    ((same(a = a, b = c) && same(a = b, b = d)) || (same(a = a, b = d) && same(a = b, b = c)))

  private def jumps(section: Vector[Place.Point], others: Vector[Vector[Place.Point]]): Boolean =
    def crosses(a: Place.Point, b: Place.Point, point: Place.Point): Boolean =
      val (ax, ay) = xy(a)
      val (bx, by) = xy(b)
      val (x, y) = xy(point)
      (ay > y) != (by > y) && x < (bx - ax) * (y - ay) / (by - ay) + ax
    others.flatMap(_.headOption).exists { point =>
      val closed = section.lastOption.toVector ++ section
      closed.sliding(2).count {
        case Vector(a, b) => crosses(a = a, b = b, point = point)
        case _            => false
      } % 2 == 1
    }
