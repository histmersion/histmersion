package com.histmersion
package util.runtime

import domain.kernel.problem.{Outcome, Problem, Problems}
import util.nonempty.NonEmptyVector

import java.io.{InputStream, IOException}
import java.util.concurrent.atomic.AtomicBoolean

import scala.caps.SharedCapability

trait Request extends SharedCapability:
  def next(): Either[Problems, Option[Vector[Byte]]]

object Request:
  def lend[A](stream: InputStream, chunk: Response.ChunkSize)(work: (Request^ -> A)^): A =
    val closed = AtomicBoolean(false)
    val request = new Request:
      def next(): Either[Problems, Option[Vector[Byte]]] =
        if closed.get() then Left(NonEmptyVector.one(Refused.Closed))
        else
          try
            val bytes = stream.readNBytes(Response.ChunkSize.count(chunk))
            Right(Option.when(bytes.nonEmpty)(bytes.toVector))
          catch case _: IOException => Left(NonEmptyVector.one(Refused.Disconnected))
    try work(request)
    finally
      closed.set(true)
      stream.close()

  enum Refused extends Problem derives CanEqual:
    case Closed, Disconnected
    def outcome: Outcome = Outcome.Unreachable
