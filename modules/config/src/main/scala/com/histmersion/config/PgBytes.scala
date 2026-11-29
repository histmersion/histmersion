package com.histmersion
package config

import io.github.iltotore.iron.constraint.numeric.{Multiple, Positive}

import scala.util.Try
import com.histmersion.lint.{movesTo, FeaturePlace}

@movesTo(FeaturePlace.UtilDatabase)
type PgBytes = PgBytes.T

object PgBytes extends Newtype[Long, Positive & Multiple[1024L]]:

  enum Scale(val bytes: Long):
    case TB extends Scale(1L << 40)
    case GB extends Scale(1L << 30)
    case MB extends Scale(1L << 20)
    case kB extends Scale(1L << 10)

  def of(count: Long, scale: Scale): Option[PgBytes] =
    Try(Math.multiplyExact(count, scale.bytes)).toOption.flatMap(option)

  def megabytes(count: Int): PgBytes = applyUnsafe(math.max(1L, count.toLong) * Scale.MB.bytes)

  def share(ram: ByteCount, divisor: Int, least: PgBytes, most: Option[PgBytes]): PgBytes =
    val whole = math.max(1L, ram.wholeMegabytes / divisor) * Scale.MB.bytes
    val bounded = most.fold(whole)(m => math.min(m.value, whole))
    applyUnsafe(math.max(least.value, bounded))

  extension (b: PgBytes)
    def written: PgSize.Written =
      val scale = Scale.values.find(s => b.value % s.bytes == 0).getOrElse(Scale.kB)
      PgSize.Written.of(b.value / scale.bytes, scale)
