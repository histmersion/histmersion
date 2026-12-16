package com.histmersion
package util.data.exchange

import util.data.verified.exchange.Lifecycle

enum ApplyState derives CanEqual:
  case Running, Done, Failed, Interrupted

  def terminal: ApplyState.Terminal =
    if Lifecycle.terminal(verified) then ApplyState.Terminal.Yes else ApplyState.Terminal.No

  def swapped(expected: ApplyState, to: ApplyState): Option[ApplyState] =
    Option.when(Lifecycle.swaps(current = verified, expected = expected.verified, to = to.verified))(to)

  private def verified: Lifecycle = this match
    case Running     => Lifecycle.Running
    case Done        => Lifecycle.Done
    case Failed      => Lifecycle.Failed
    case Interrupted => Lifecycle.Interrupted

object ApplyState:
  enum Terminal derives CanEqual:
    case Yes, No
