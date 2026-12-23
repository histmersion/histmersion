package com.histmersion
package util.database

import domain.kernel.problem.{Fault, Outcome, Problem}

enum DatabaseProblem extends Problem derives CanEqual:
  case Unreachable(url: DatabaseSettings.Url, fault: Fault)
  case Disconnected(fault: Fault)
  case QueryRoleUnavailable(login: DatabaseSettings.Login, fault: Fault)
  case Held(holder: Instance.Holder)
  case Quiescing
  case Fenced
  case WritesInFlight(outstanding: Writes.Outstanding)
  case SchemaBehind(found: Schema.Version, required: Schema.Version)
  case Unreadable(table: Schema.Table, column: Schema.Column)
  case UncorrectedSpan(table: Schema.Table, column: Schema.Column)
  case UncorrectableSpan(table: Schema.Table, column: Schema.Column)
  case UnregisteredMaintenanceTable(table: Schema.Table)
  case MissingMaintenanceTable(table: Schema.Table)
  case MissingStatistics

  def outcome: Outcome = this match
    case Unreachable(_, _)               => Outcome.Unreachable
    case Disconnected(_)                 => Outcome.Unavailable
    case QueryRoleUnavailable(_, _)      => Outcome.Unavailable
    case Held(_)                         => Outcome.Conflict
    case Quiescing                       => Outcome.Unavailable
    case Fenced                          => Outcome.Conflict
    case WritesInFlight(_)               => Outcome.Conflict
    case SchemaBehind(_, _)              => Outcome.Unavailable
    case Unreadable(_, _)                => Outcome.Fault
    case UncorrectedSpan(_, _)           => Outcome.Conflict
    case UncorrectableSpan(_, _)         => Outcome.Conflict
    case UnregisteredMaintenanceTable(_) => Outcome.Refused
    case MissingMaintenanceTable(_)      => Outcome.NotFound
    case MissingStatistics               => Outcome.Fault
