package com.histmersion
package util.log.stored

import domain.kernel.entity.Id
import util.log.Trace
import util.log.LogService.Event

import com.augustnagro.magnum.{sql, Frag}

final case class StagedRow(
    seq: Long,
    id: Id[Event],
    at: Event.At,
    trace: Id[Trace],
    label: Option[Trace.Label],
    table: Event.Table,
    op: String,
    rows: Option[Event.Count],
    keys: Vector[Event.Key],
    citekeys: Vector[Event.Key]
):
  def event: Option[Event] =
    StoredChange.ofOp(op).map { change =>
      val jobs = if table == StagedRow.jobs then keys.map(Event.Subject.Job(_)) else Vector.empty
      Event(
        id = id,
        at = at,
        trace = Trace(id = trace, label = label),
        actor = Event.Actor.Database,
        subjects = citekeys.map(Event.Subject.Source(_)) ++ jobs,
        what = Event.What.Written(table = table, change = change.change, rows = rows, keys = keys)
      )
    }

object StagedRow:
  type Tuple = (
      (Long, Id[Event], Event.At, Id[Trace]),
      (Option[Trace.Label], Event.Table, String, Option[Event.Count]),
      (Vector[Event.Key], Vector[Event.Key])
  )

  def fromTuple(tuple: Tuple): StagedRow =
    StagedRow(
      seq = tuple._1._1,
      id = tuple._1._2,
      at = tuple._1._3,
      trace = tuple._1._4,
      label = tuple._2._1,
      table = tuple._2._2,
      op = tuple._2._3,
      rows = tuple._2._4,
      keys = tuple._3._1,
      citekeys = tuple._3._2
    )

  def jobs: Event.Table = Event.Table("jobs")

  def selected: Frag = sql"seq, id, at, trace, label, tbl, op, rows, keys, citekeys"
