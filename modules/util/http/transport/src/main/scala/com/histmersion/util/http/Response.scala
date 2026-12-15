package com.histmersion
package util.http

import domain.kernel.problem.Problems
import kernel.Newtype
import util.storage.Content
import util.storage.Files

import io.github.iltotore.iron.constraint.any.Pure

import scala.caps.SharedCapability

final case class Response(status: Status, headers: Vector[Header], body: Content):
  def diagnostic(from: Url): Response.Diagnostic = Response.Diagnostic.of(from, status, body)

  def header(name: Header.Name): Option[Header.Value] =
    headers.collectFirst { case Header(found, value) if found.sameAs(name) == Header.Match.Same => value }

  def redirect(from: Url): Option[Url] =
    if Response.redirecting.contains(status) then header(Header.Name("Location")).flatMap(from.resolved) else None

  def retryAfter: Option[Response.Wait] =
    header(Header.Name("Retry-After")).flatMap(_.text.trim.toLongOption).filter(_ >= 0L).map(Response.Wait.of)

object Response:
  type Diagnostic = Diagnostic.T
  object Diagnostic extends Newtype[String, Pure]:
    private[Response] def of(from: Url, status: Status, body: Content): Diagnostic = carry(
      s"${from.host.map(_.name).getOrElse(from.text)} answered HTTP ${Status.description(status)} at ${from.text} — ${body.text}"
    )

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
