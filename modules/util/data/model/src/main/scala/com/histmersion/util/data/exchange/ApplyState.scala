package com.histmersion
package util.data.exchange

import util.data.verified.exchange.Lifecycle

enum ApplyState derives CanEqual:
  case Running, Done, Failed, Interrupted

  def terminal: Boolean = Lifecycle.terminal(verified)

  def swapped(expected: ApplyState, to: ApplyState): Option[ApplyState] =
    Option.when(Lifecycle.swapped(current = verified, expected = expected.verified, to = to.verified).isDefined)(to)

  private def verified: Lifecycle = this match
    case Running     => Lifecycle.Running
    case Done        => Lifecycle.Done
    case Failed      => Lifecycle.Failed
    case Interrupted => Lifecycle.Interrupted
