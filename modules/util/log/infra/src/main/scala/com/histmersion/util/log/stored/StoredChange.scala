package com.histmersion
package util.log.stored

import util.log.LogService.Event

import java.util.Locale

enum StoredChange(val change: Event.Change):
  case Insert extends StoredChange(Event.Change.Insert)
  case Update extends StoredChange(Event.Change.Update)
  case Delete extends StoredChange(Event.Change.Delete)
  case Truncate extends StoredChange(Event.Change.Truncate)

  def word: String = toString

  def op: String = toString.toLowerCase(Locale.ROOT)

object StoredChange:
  def of(change: Event.Change): StoredChange = change match
    case Event.Change.Insert   => Insert
    case Event.Change.Update   => Update
    case Event.Change.Delete   => Delete
    case Event.Change.Truncate => Truncate

  def read(word: String): Option[StoredChange] = values.find(stored => stored.word == word)

  def ofOp(op: String): Option[StoredChange] = values.find(stored => stored.op == op)
