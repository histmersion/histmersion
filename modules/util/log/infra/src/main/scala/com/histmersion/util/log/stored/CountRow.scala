package com.histmersion
package util.log.stored

import util.log.LogService.Event

import com.augustnagro.magnum.{sql, Frag}

final case class CountRow(minute: Event.At, table: Event.Table, op: String, count: Event.Count):
  def tally: Option[Event.Tally] =
    StoredChange
      .ofOp(op)
      .map(change => Event.Tally(minute = minute, table = table, change = change.change, count = count))

object CountRow:
  type Tuple = (Event.At, Event.Table, String, Event.Count)

  def fromTuple(tuple: Tuple): CountRow = CountRow(minute = tuple._1, table = tuple._2, op = tuple._3, count = tuple._4)

  def selected: Frag = sql"minute, tbl, op, n"
