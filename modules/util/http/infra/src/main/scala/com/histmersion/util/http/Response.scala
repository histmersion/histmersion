package com.histmersion.util.http

import com.histmersion.kernel.Newtype
import com.histmersion.util.storage.Content
import io.github.iltotore.iron.constraint.any.Pure

final case class Response(status: Status, headers: Vector[Header], body: Content):
  def header(name: Header.Name): Option[Header.Value] =
    headers.collectFirst { case Header(found, value) if found.sameAs(name) == Header.Match.Same => value }

  def retryAfter: Option[Response.Wait] =
    header(Header.Name("Retry-After")).flatMap(_.text.trim.toLongOption).filter(_ >= 0L).map(Response.Wait.of)

object Response:
  type Wait = Wait.T
  object Wait extends Newtype[Long, Pure]:
    private[Response] def of(seconds: Long): Wait = carry(seconds)
