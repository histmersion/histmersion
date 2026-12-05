package com.histmersion.web.kernel.request

import com.histmersion.api.kernel.problem.Error

enum Loaded[+A] derives CanEqual:
  case Idle
  case Loading(last: Option[A])
  case Ready(value: A)
  case Failed(error: Error)
  case Garbled
  case Unreachable(last: Option[A])

  def shown: Option[A] = this match
    case Ready(value)      => Some(value)
    case Loading(last)     => last
    case Unreachable(last) => last
    case Idle | Garbled    => None
    case Failed(_)         => None

  def after[B >: A](previous: Loaded[B]): Loaded[B] = this match
    case Loading(_)     => Loading(previous.shown)
    case Unreachable(_) => Unreachable(previous.shown)
    case Idle           => Idle
    case Ready(value)   => Ready(value)
    case Failed(error)  => Failed(error)
    case Garbled        => Garbled
