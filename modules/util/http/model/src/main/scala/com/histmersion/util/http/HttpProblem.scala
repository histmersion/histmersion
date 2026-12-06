package com.histmersion.util.http

import com.histmersion.domain.kernel.problem.{Fault, Outcome, Problem}

enum HttpProblem extends Problem derives CanEqual:
  case Malformed(url: Url)
  case Unreachable(url: Url, fault: Fault)
  case Unresolved(host: Url.Host, fault: Fault)

  def outcome: Outcome = this match
    case Malformed(_)      => Outcome.Usage
    case Unreachable(_, _) => Outcome.Unreachable
    case Unresolved(_, _)  => Outcome.Unreachable
