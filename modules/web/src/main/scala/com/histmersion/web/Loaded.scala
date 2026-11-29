package com.histmersion
package web

import com.histmersion.api.Api

import scala.util.{Failure, Success, Try}

enum Loaded[+A] derives CanEqual:
  case Idle
  case Loading(last: Option[A])
  case Ready(value: A)
  case Failed(status: ApiFailure.Status, error: Api.Error)
  case Unreachable(last: Option[A])

  def shown: Option[A] = this match
    case Ready(a)       => Some(a)
    case Loading(l)     => l
    case Unreachable(l) => l
    case Idle           => None
    case Failed(_, _)   => None

  def isLoading: Boolean = this match
    case Loading(_) => true
    case _          => false

object Loaded:

  def of[A](outcome: Try[A], last: Option[A]): Loaded[A] = outcome match
    case Success(a)                    => Ready(a)
    case Failure(f: ApiFailure)        => Failed(f.status, f.error)
    case Failure(_: ServerUnreachable) => Unreachable(last)
    case Failure(other)                => Failed(ApiFailure.Status(0), ServerUnreachable.unexpected(other))
