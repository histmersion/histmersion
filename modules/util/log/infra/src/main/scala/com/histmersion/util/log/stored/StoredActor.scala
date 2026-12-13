package com.histmersion
package util.log.stored

import util.log.LogService.Event

enum StoredActor(val actor: Event.Actor):
  case Client extends StoredActor(Event.Actor.Client)
  case Worker extends StoredActor(Event.Actor.Worker)
  case Server extends StoredActor(Event.Actor.Server)
  case Database extends StoredActor(Event.Actor.Database)

  def word: String = toString

object StoredActor:
  def of(actor: Event.Actor): StoredActor = actor match
    case Event.Actor.Client   => Client
    case Event.Actor.Worker   => Worker
    case Event.Actor.Server   => Server
    case Event.Actor.Database => Database

  def read(word: String): Option[StoredActor] = values.find(stored => stored.word == word)
