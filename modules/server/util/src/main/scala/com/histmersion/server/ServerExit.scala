package com.histmersion
package server

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

enum ServerExit derives CanEqual:
  case Stopped, Usage, Found, Failed
  case Restarting(asked: ServerExit.Code)

  def code: Int = this match
    case Stopped           => 0
    case Usage             => 1
    case Found             => 2
    case Failed            => 3
    case Restarting(asked) => asked.status

object ServerExit:
  type Code = Code.T
  object Code extends Newtype[Int, Pure]:
    extension (code: Code) def status: Int = unwrap(code)
