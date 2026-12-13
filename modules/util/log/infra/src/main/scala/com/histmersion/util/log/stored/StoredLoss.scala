package com.histmersion
package util.log.stored

import util.log.LogService.Event

enum StoredLoss(val loss: Event.Loss):
  case QueueFull extends StoredLoss(Event.Loss.QueueFull)
  case DatabaseBacklog extends StoredLoss(Event.Loss.DatabaseBacklog)

  def word: String = toString

object StoredLoss:
  def of(loss: Event.Loss): StoredLoss = loss match
    case Event.Loss.QueueFull       => QueueFull
    case Event.Loss.DatabaseBacklog => DatabaseBacklog

  def read(word: String): Option[StoredLoss] = values.find(stored => stored.word == word)
