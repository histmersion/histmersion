package com.histmersion
package util.log

import domain.kernel.problem.{Outcome, Problem}
import util.log.LogService.Event

enum LogProblem extends Problem derives CanEqual:
  case UnreadableTrace(text: Query.TraceText)
  case UnreadableBound(bound: Query.Bound)
  case UnreadableCursor(cursor: Query.CursorText)
  case UnknownKind(kind: Query.KindName)
  case UnknownStore(store: Query.StoreName)
  case Unrecorded(problem: Event.ProblemId)
  case Unnamed(file: Event.Journal.Name)

  def outcome: Outcome = this match
    case UnreadableTrace(_)  => Outcome.Usage
    case UnreadableBound(_)  => Outcome.Usage
    case UnreadableCursor(_) => Outcome.Usage
    case UnknownKind(_)      => Outcome.Usage
    case UnknownStore(_)     => Outcome.Usage
    case Unrecorded(_)       => Outcome.NotFound
    case Unnamed(_)          => Outcome.Fault
