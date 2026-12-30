package com.histmersion
package util.data.registry

import kernel.Newtype
import util.data.exchange.Entry
import util.database.Schema

import io.github.iltotore.iron.constraint.any.Pure

final case class OwnedTable(name: Schema.Table, transfer: OwnedTable.Transfer) derives CanEqual

object OwnedTable:
  def carried(name: Schema.Table, entries: Entry.Name*): OwnedTable =
    OwnedTable(name, Transfer.Carried(entries.toVector))
  def derived(name: Schema.Table, reason: Reason): OwnedTable = OwnedTable(name, Transfer.Derived(reason))
  def rebuildable(name: Schema.Table, reason: Reason): OwnedTable = OwnedTable(name, Transfer.Rebuildable(reason))
  def local(name: Schema.Table, reason: Reason): OwnedTable = OwnedTable(name, Transfer.Local(reason))

  enum Transfer derives CanEqual:
    case Carried(entries: Vector[Entry.Name])
    case Derived(reason: Reason)
    case Rebuildable(reason: Reason)
    case Local(reason: Reason)

  type Reason = Reason.T
  object Reason extends Newtype[String, Pure]
