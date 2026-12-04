package com.histmersion.util.database

import com.histmersion.domain.kernel.problem.{Outcome, Problem}

enum DatabaseProblem extends Problem derives CanEqual:
  case Held(holder: Instance.Holder)
  case Quiescing
  case WritesInFlight(outstanding: Writes.Outstanding)
  case SchemaBehind(found: Schema.Version, required: Schema.Version)
  case Unreadable(table: Schema.Table, column: Schema.Column)

  def outcome: Outcome = this match
    case Held(_)            => Outcome.Conflict
    case Quiescing          => Outcome.Unavailable
    case WritesInFlight(_)  => Outcome.Conflict
    case SchemaBehind(_, _) => Outcome.Unavailable
    case Unreadable(_, _)   => Outcome.Fault
