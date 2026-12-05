package com.histmersion.cli.kernel

import com.histmersion.api.kernel.problem.Outcome

enum Exit(val code: Int) derives CanEqual:
  case Done extends Exit(0)
  case Usage extends Exit(1)
  case Refused extends Exit(2)
  case Unreachable extends Exit(3)
  case NotFound extends Exit(4)
  case Conflict extends Exit(5)
  case Unavailable extends Exit(6)
  case Fault extends Exit(7)
  case Unknown extends Exit(8)

object Exit:
  def of(outcome: Outcome): Exit = outcome match
    case Outcome.Usage       => Usage
    case Outcome.Refused     => Refused
    case Outcome.Unreachable => Unreachable
    case Outcome.NotFound    => NotFound
    case Outcome.Conflict    => Conflict
    case Outcome.Unavailable => Unavailable
    case Outcome.Fault       => Fault
    case Outcome.Unknown     => Unknown
