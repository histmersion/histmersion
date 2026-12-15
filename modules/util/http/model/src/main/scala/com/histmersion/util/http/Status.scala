package com.histmersion
package util.http

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

type Status = Status.T

object Status extends Newtype[Int, Pure]:
  private[http] def description(status: Status): String = unwrap(status).toString

  extension (status: Status)
    def family: Family = unwrap(status) / 100 match
      case 1 => Family.Informational
      case 2 => Family.Success
      case 3 => Family.Redirection
      case 4 => Family.ClientError
      case _ => Family.ServerError

  private[http] def of(code: Int): Status = carry(code)

  enum Family derives CanEqual:
    case Informational, Success, Redirection, ClientError, ServerError
