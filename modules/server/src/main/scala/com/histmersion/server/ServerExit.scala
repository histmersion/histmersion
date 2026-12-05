package com.histmersion.server

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure

enum ServerExit derives CanEqual:
  case Stopped, Usage, Failed
  case Restarting(asked: ServerExit.Code)

  def code: Int = this match
    case Stopped           => 0
    case Usage             => 1
    case Failed            => 3
    case Restarting(asked) => asked.status

object ServerExit:
  type Code = Code.T
  object Code extends Newtype[Int, Pure]:
    extension (code: Code) def status: Int = unwrap(code)
