package com.histmersion
package util.storage

import domain.kernel.problem.{Fault, Outcome, Problem}

enum StorageProblem extends Problem derives CanEqual:
  case Missing(location: Location, key: Key)
  case NotAFile(location: Location, key: Key)
  case NotADirectory(location: Location, key: Key)
  case OutsideRoot(location: Location, key: Key)
  case Unmounted(location: Location, root: Root, fault: Fault)
  case Absent(location: Location, root: Root)
  case Failed(location: Location, key: Key, fault: Fault)
  case Unlisted(location: Location, key: Key)
  case Linked(location: Location, key: Key)
  case InvalidRange(location: Location, key: Key)
  case ReadOnly(location: Location, key: Key)

  def outcome: Outcome = this match
    case Missing(_, _)       => Outcome.NotFound
    case Absent(_, _)        => Outcome.NotFound
    case NotAFile(_, _)      => Outcome.Conflict
    case NotADirectory(_, _) => Outcome.Conflict
    case OutsideRoot(_, _)   => Outcome.Conflict
    case Unmounted(_, _, _)  => Outcome.Unavailable
    case Failed(_, _, _)     => Outcome.Fault
    case Unlisted(_, _)      => Outcome.Fault
    case Linked(_, _)        => Outcome.Refused
    case InvalidRange(_, _)  => Outcome.Fault
    case ReadOnly(_, _)      => Outcome.Refused
