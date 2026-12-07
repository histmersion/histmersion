package com.histmersion.util.http

import com.histmersion.kernel.Newtype
import com.histmersion.util.storage.Content
import com.histmersion.util.storage.Files
import com.histmersion.domain.kernel.problem.Problems
import scala.caps.SharedCapability
import io.github.iltotore.iron.constraint.any.Pure

final case class Response(status: Status, headers: Vector[Header], body: Content):
  def header(name: Header.Name): Option[Header.Value] =
    headers.collectFirst { case Header(found, value) if found.sameAs(name) == Header.Match.Same => value }

  def redirect(from: Url): Option[Url] =
    if Response.redirecting.contains(status) then header(Header.Name("Location")).flatMap(from.resolved) else None

  def retryAfter: Option[Response.Wait] =
    header(Header.Name("Retry-After")).flatMap(_.text.trim.toLongOption).filter(_ >= 0L).map(Response.Wait.of)

object Response:
  trait Consumer extends SharedCapability:
    def consume(head: Response, chunks: Files.Chunks^): Either[Problems, Unit]

  private def redirecting: Set[Status] = Set(Status(301), Status(302), Status(303), Status(307), Status(308))

  type Wait = Wait.T
  object Wait extends Newtype[Long, Pure]:
    private[Response] def of(seconds: Long): Wait = carry(seconds)

  type Largest = Largest.T
  object Largest extends Newtype[Long, Pure]:
    extension (largest: Largest)
      private[http] def admits(size: Long): Boolean = size <= unwrap(largest)

      private[http] def bytes: Long = unwrap(largest).max(0L).min(Int.MaxValue.toLong - 1L)

      private[http] def streamBytes: Long = unwrap(largest).max(0L)
