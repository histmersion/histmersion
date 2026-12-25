package com.histmersion
package kernel.boundary.db

import java.sql.SQLException

import scala.annotation.tailrec

object ConcurrentUpdate:
  private val uniqueViolation = "23505"
  private val internalError = "XX000"
  private val overtaken = "tuple concurrently updated"

  @tailrec
  def unapply(failure: Throwable): Boolean = failure match
    case refused: SQLException if raced(refused) => true
    case other                                   =>
      Option(other.getCause) match
        case Some(cause) if cause ne other => unapply(cause)
        case _                             => false

  private def raced(refused: SQLException): Boolean =
    refused.getSQLState == uniqueViolation ||
      (refused.getSQLState == internalError && Option(refused.getMessage).exists(_.contains(overtaken)))
