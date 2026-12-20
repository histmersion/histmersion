package com.histmersion
package util.runtime

import java.util.concurrent.{CompletableFuture, ConcurrentHashMap}

import scala.util.control.NonFatal

final class SingleFlight[K, A]:
  private val flights = ConcurrentHashMap[K, CompletableFuture[A]]()

  def run(key: K)(work: => A): SingleFlight.Taken[A] =
    val mine = CompletableFuture[A]()
    Option(flights.putIfAbsent(key, mine)) match
      case Some(theirs) => SingleFlight.Taken(theirs.join(), SingleFlight.Role.Joined)
      case None         =>
        try
          val answer = work
          val _ = mine.complete(answer)
          SingleFlight.Taken(answer, SingleFlight.Role.Led)
        catch
          case interrupted: InterruptedException =>
            val _ = mine.completeExceptionally(interrupted)
            throw interrupted
          case NonFatal(failure) =>
            val _ = mine.completeExceptionally(failure)
            throw failure
        finally
          val _ = flights.remove(key, mine)

object SingleFlight:
  enum Role derives CanEqual:
    case Led, Joined

  final case class Taken[+A](answer: A, role: Role)
