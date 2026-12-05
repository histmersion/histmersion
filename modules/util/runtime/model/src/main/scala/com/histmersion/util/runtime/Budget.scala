package com.histmersion.util.runtime

import java.time.Duration
import java.util.concurrent.atomic.AtomicReference
import scala.util.control.NonFatal

final case class Budget(limit: Duration, worker: Generation.Worker):
  def spend[A](work: => A): Budget.Outcome[A] =
    val answer = AtomicReference[Option[Budget.Answer[A]]](None)
    val running = Thread
      .ofVirtual()
      .name(Generation.Worker.threadName(worker))
      .start(() =>
        val answered =
          try Budget.Answer.Value(work)
          catch
            case NonFatal(failure)     => Budget.Answer.Failed(failure)
            case linkage: LinkageError => Budget.Answer.Failed(linkage)
        answer.set(Some(answered))
      )
    if !running.join(limit) then
      running.interrupt()
      Budget.Outcome.Overran
    else
      answer.get() match
        case Some(Budget.Answer.Value(value))    => Budget.Outcome.Kept(value)
        case Some(Budget.Answer.Failed(failure)) => throw failure
        case None                                => Budget.Outcome.Lost

object Budget:
  enum Outcome[+A]:
    case Kept(value: A)
    case Overran
    case Lost

  private enum Answer[+A]:
    case Value(value: A)
    case Failed(failure: Throwable)
