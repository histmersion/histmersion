package com.histmersion
package util.runtime

import domain.kernel.database.ReadTx

import java.time.Duration
import java.util.concurrent.atomic.{AtomicBoolean, AtomicReference}

import scala.util.NotGiven
import scala.util.control.NonFatal

final class OwnedWork[A] private[runtime] (
    thread: AtomicReference[Option[Thread]],
    stopping: AtomicBoolean,
    completed: Signal[OwnedWork.Answer[A]]
):
  def answer: Option[OwnedWork.Answer[A]] = completed.value

  def stop(grace: Duration): OwnedWork.Stopped =
    stopping.set(true)
    thread.get().foreach(_.interrupt())
    if completed.await(grace).isDefined then OwnedWork.Stopped.WithinGrace else OwnedWork.Stopped.Overran

object OwnedWork:
  enum Stopped derives CanEqual:
    case WithinGrace, Overran

  enum Answer[+A]:
    case Completed(value: A)
    case Interrupted
    case Failed(failure: Throwable)

  def start[A](body: => A)(using scope: Scope, outsideTransaction: NotGiven[ReadTx]): OwnedWork[A]^{scope} =
    val thread = AtomicReference(Option.empty[Thread])
    val stopping = AtomicBoolean(false)
    val completed = Signal[Answer[A]]()
    val _ = scope.started {
      thread.set(Some(Thread.currentThread()))
      val answer =
        try if stopping.get() then Answer.Interrupted else Answer.Completed(body)
        catch
          case _: InterruptedException => Answer.Interrupted
          case NonFatal(failure)       => Answer.Failed(failure)
      completed.complete(answer)
    }
    OwnedWork(thread, stopping, completed)
