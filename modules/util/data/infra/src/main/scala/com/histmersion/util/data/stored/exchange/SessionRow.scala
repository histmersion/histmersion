package com.histmersion
package util.data.stored.exchange

import domain.kernel.problem.Problems
import util.data.exchange.{Bundle, Session}

import io.scalaland.chimney.dsl.*

final private[data] case class SessionRow(
    bundle: Bundle.Digest,
    resolutions: ResolutionRow.Json,
    updatedAt: Bundle.Time
):
  def model: Either[Problems, Session] = ResolutionRow.Json.parsed(resolutions).map { parsed =>
    this
      .into[Session]
      .withFieldConst(_.resolutions, parsed)
      .withFieldComputed(_.updatedAt, value => Some(value.updatedAt))
      .transform
  }

private[data] object SessionRow:
  type Columns = ((Bundle.Digest, ResolutionRow.Json), Bundle.Time)
  def of(value: Columns): SessionRow = value
    .into[SessionRow]
    .withFieldRenamed(_._1._1, _.bundle)
    .withFieldRenamed(_._1._2, _.resolutions)
    .withFieldRenamed(_._2, _.updatedAt)
    .transform
