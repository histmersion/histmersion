package com.histmersion
package web

import scala.collection.mutable
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
final class BoundedCache[K, V](
    val maxEntries: BoundedCache.MaxEntries,
    val maxWeight: BoundedCache.MaxWeight = BoundedCache.MaxWeight(Long.MaxValue),
    weigh: V => BoundedCache.Weighed = (_: V) => BoundedCache.Weighed(0L)
)(using CanEqual[K, K]):
  require(maxEntries.value > 0, "a cache holds at least one entry")
  private val entries = mutable.LinkedHashMap.empty[K, (V, Long)]
  private var total = 0L

  def size: BoundedCache.Stats.Entries = BoundedCache.Stats.Entries.of(entries)
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def weight: BoundedCache.Stats.Weight = BoundedCache.Stats.Weight(total)
  def keys: List[K] = entries.keys.toList
  def contains(k: K): Boolean = entries.contains(k)

  def get(k: K): Option[V] =
    entries.remove(k).map { e =>
      entries(k) = e
      e._1
    }

  def peek(k: K): Option[V] = entries.get(k).map(_._1)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def put(k: K, v: V): Unit =
    drop(k)
    val w = math.max(0L, weigh(v).value)
    entries(k) = (v, w)
    total += w
    evict(k)

  def getOrElseUpdate(k: K, v: => V): V =
    get(k) match
      case Some(x) => x
      case None    =>
        val x = v
        put(k, x)
        x

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def reweigh(k: K, w: BoundedCache.ReweighW): Unit =
    entries.get(k).foreach { (v, old) =>
      entries(k) = (v, math.max(0L, w.value))
      total += math.max(0L, w.value) - old
      evict(k)
    }

  def remove(k: K): Option[V] = drop(k)

  def clear(): Unit =
    entries.clear()
    total = 0L

  private def drop(k: K): Option[V] =
    entries.remove(k).map { (v, w) =>
      total -= w
      v
    }

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def evict(keep: K): Unit =
    val it = entries.keysIterator
    val victims = mutable.ListBuffer.empty[K]
    var n = entries.size
    var t = total
    while (n > maxEntries.value || t > maxWeight.value) && it.hasNext do
      val k = it.next()
      if k != keep then
        victims += k
        n -= 1
        t -= entries(k)._2
    victims.foreach(drop)

object BoundedCache:
  type MaxEntries = MaxEntries.T
  object MaxEntries extends Newtype[Int, Pure]
  type MaxWeight = MaxWeight.T
  object MaxWeight extends Newtype[Long, Pure]
  type Weighed = Weighed.T
  object Weighed extends Newtype[Long, Pure]

  type ReweighW = ReweighW.T
  object ReweighW extends Newtype[Long, Pure]

  final case class Stats(
      entries: Stats.Entries,
      maxEntries: Stats.MaxEntries,
      weight: Stats.Weight,
      maxWeight: Stats.MaxWeight
  )

  object Stats:
    type Entries = Entries.T
    object Entries extends Newtype[Int, Pure], CountOf
    type MaxEntries = MaxEntries.T
    object MaxEntries extends Newtype[Int, Pure]
    type Weight = Weight.T
    object Weight extends Newtype[Long, Pure]
    type MaxWeight = MaxWeight.T
    object MaxWeight extends Newtype[Long, Pure]

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def stats(c: BoundedCache[?, ?]): Stats =
    Stats(c.size, Stats.MaxEntries(c.maxEntries.value), c.weight, Stats.MaxWeight(c.maxWeight.value))
