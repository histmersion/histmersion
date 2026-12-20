package com.histmersion
package web.explore.timeline

import api.kernel.time.Year
import api.library.search.Histogram
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import scala.math.max

final case class Bar(left: Fraction, right: Fraction, height: Fraction, bucket: Histogram.Bucket) derives CanEqual:
  def width: Fraction = right - left

object Bar:
  type Tally = Tally.T

  object Tally extends Newtype[Int, Pure]:
    def of(count: Histogram.Count): Tally = lift.carried[Histogram.Count, Pure](count)

    extension (tally: Tally) private[Bar] def number: Double = unwrap(tally).toDouble

    private[Bar] def most(counts: Vector[Tally]): Double = max(0, counts.map(unwrap).maxOption.getOrElse(0)).toDouble

  def of(span: Interval, buckets: Vector[Histogram.Bucket]): Vector[Bar] =
    val most = Tally.most(buckets.map(bucket => Tally.of(bucket.count)))
    buckets
      .filterNot(bucket => bucket.start == Year(0L) && bucket.end == Year(0L))
      .map { bucket =>
        Bar(
          left = span.place(Astronomical.of(bucket.start)).clipped,
          right = span.place(Astronomical.of(bucket.end).plus(Astronomical.Length.one)).clipped,
          height = Fraction.ratio(part = Tally.of(bucket.count).number, whole = most),
          bucket = bucket
        )
      }
      .filterNot(bar => bar.right <= bar.left)

  def under(bars: Vector[Bar], pointer: Fraction): Option[Bar] =
    bars.foldLeft(Option.empty[Bar])((found, bar) =>
      found.orElse(Option.when(bar.left <= pointer && !(bar.right <= pointer))(bar))
    )
