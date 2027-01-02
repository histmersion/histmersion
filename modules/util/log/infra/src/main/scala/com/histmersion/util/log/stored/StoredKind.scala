package com.histmersion
package util.log.stored

import util.log.LogService.Event

enum StoredKind(val kind: Event.Kind):
  case RequestAnswered extends StoredKind(Event.Kind.RequestAnswered)
  case RequestAbandoned extends StoredKind(Event.Kind.RequestAbandoned)
  case RequestsCounted extends StoredKind(Event.Kind.RequestsCounted)
  case ProviderCalled extends StoredKind(Event.Kind.ProviderCalled)
  case Written extends StoredKind(Event.Kind.Written)
  case ProblemRaised extends StoredKind(Event.Kind.ProblemRaised)
  case Lost extends StoredKind(Event.Kind.Lost)
  case ToolCalled extends StoredKind(Event.Kind.ToolCalled)
  case WritesCounted extends StoredKind(Event.Kind.WritesCounted)

  def word: String = toString

object StoredKind:
  def of(kind: Event.Kind): StoredKind = kind match
    case Event.Kind.RequestAnswered  => RequestAnswered
    case Event.Kind.RequestAbandoned => RequestAbandoned
    case Event.Kind.RequestsCounted  => RequestsCounted
    case Event.Kind.ProviderCalled   => ProviderCalled
    case Event.Kind.Written          => Written
    case Event.Kind.ProblemRaised    => ProblemRaised
    case Event.Kind.Lost             => Lost
    case Event.Kind.ToolCalled       => ToolCalled
    case Event.Kind.WritesCounted    => WritesCounted

  def read(word: String): Option[StoredKind] = values.find(stored => stored.word == word)
