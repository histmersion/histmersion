package com.histmersion
package util.log

import kernel.Newtype
import util.log.LogService.Event

import io.github.iltotore.iron.constraint.any.Pure

final case class Retention(ordinary: Retention.Days, problems: Retention.Days, largest: Retention.Bytes)
    derives CanEqual:
  def ordinaryBefore(now: Event.At): Event.At = now.daysBefore(ordinary)

  def problemsBefore(now: Event.At): Event.At = now.daysBefore(problems)

  def before(keeping: Event.Keeping, now: Event.At): Event.At = keeping match
    case Event.Keeping.Ordinary => ordinaryBefore(now)
    case Event.Keeping.Problem  => problemsBefore(now)

object Retention:
  type Days = Days.T
  object Days extends Newtype[Int, Pure]:
    private[log] def counted(days: Days): Long = unwrap(days).max(0).toLong

  type Minutes = Minutes.T
  object Minutes extends Newtype[Int, Pure]:
    private[log] def counted(minutes: Minutes): Long = unwrap(minutes).max(1).toLong

  type Bytes = Bytes.T
  object Bytes extends Newtype[Long, Pure]:
    private[log] def of(bytes: Long): Bytes = carry(bytes)
    private[log] def counted(bytes: Bytes): Long = unwrap(bytes)

  final case class Footprint(bytes: Bytes, rows: Event.Count, dead: Event.Count) derives CanEqual

  def excess(footprint: Footprint, largest: Bytes): Event.Count =
    val rows = Event.Count.rowsOf(footprint.rows)
    if rows <= 0L then Event.Count.zero
    else
      val all = rows + Event.Count.rowsOf(footprint.dead).max(0L)
      val perRow = (Bytes.counted(footprint.bytes).toDouble / all.toDouble).max(1.0)
      val over = perRow * rows.toDouble - Bytes.counted(largest).toDouble
      if over <= 0.0 then Event.Count.zero
      else Event.Count.of((over / perRow).ceil.toLong)
