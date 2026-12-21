package com.histmersion
package util.runtime

import domain.kernel.database.{ReadTx, SharedScope}
import domain.kernel.problem.Problems
import util.database.Writes

import ox.{fork as forked, inScopeRunner, supervised as structured, InScopeRunner, Ox}

import java.time.Duration
import java.util.concurrent.locks.ReentrantLock

import scala.caps.SharedCapability
import scala.util.NotGiven

final class Scope private[runtime] (ox: Ox, periodic: Periodic.Monitor) extends SharedCapability:
  private[runtime] def started[A](body: => A): Fork[A]^{this} =
    SharedScope.refuseFork()
    Fork(forked(body)(using ox))

  private[runtime] def dispatcher(): Scope.Dispatcher^ = Scope.Dispatcher(inScopeRunner()(using ox))

  private[runtime] def scheduled(period: Duration, name: Periodic.Name, pause: Serial.Pause)(
      tick: () => Periodic.Attempt
  ): Unit =
    val task = periodic.task(period, name, pause)
    val _ = started(task.run(tick, periodic.report))

  def lending[A](library: Ox ?-> A): A = library(using ox)

  def lendingWith[A](resource: SharedCapability)(library: (Ox ?-> A)^{resource}): A = library(using ox)

object Scope:
  final private[runtime] class Dispatcher(runner: InScopeRunner) extends SharedCapability:
    def submit(body: => Unit): Unit = runner.async {
      val _ = forked(body)
    }

  def sleep(period: Duration): Unit =
    val waiting = ReentrantLock()
    val elapsed = waiting.newCondition()
    waiting.lock()
    try
      var left = period.toNanos
      while left > 0L do left = elapsed.awaitNanos(left)
    finally waiting.unlock()

  def supervised[C^, A](body: (Scope ?-> A)^{C}): A = structured(body(using Scope(summon[Ox], Periodic.Monitor())))

  def supervisedWith[A](resource: SharedCapability)(body: (Scope ?-> A)^{resource}): A =
    structured(body(using Scope(summon[Ox], Periodic.Monitor())))

  def supervisedWith[A](resource: SharedCapability, periodic: Periodic.Monitor)(
      body: (Scope ?-> A)^{resource}
  ): A =
    structured(body(using Scope(summon[Ox], periodic)))

  def fork[A](body: => A)(using scope: Scope, outsideTransaction: NotGiven[ReadTx]): Fork[A]^{scope} =
    scope.started(body)

  def every(period: Duration, name: Periodic.Name = Periodic.Name("background"))(
      tick: => Unit
  )(using scope: Scope, outsideTransaction: NotGiven[ReadTx]): Unit =
    scope.scheduled(period, name, Serial.Pause.waiting)(() =>
      tick
      Periodic.Attempt.Completed
    )

  def every(period: Duration, admission: Writes.Admission, name: Periodic.Name)(
      tick: => Unit
  )(using scope: Scope, outsideTransaction: NotGiven[ReadTx]): Unit =
    scope.scheduled(period, name, Serial.Pause.waiting)(() =>
      admission.lease() match
        case Left(_)      => Periodic.Attempt.Skipped
        case Right(lease) =>
          Periodic.Attempt.of(lease(tick))
    )

  def every(period: Duration, admission: Writes.Admission)(
      tick: => Unit
  )(using scope: Scope, outsideTransaction: NotGiven[ReadTx]): Unit =
    every(period, admission, Periodic.Name("background"))(tick)

  def retrying[A](period: Duration, name: Periodic.Name)(
      tick: => Either[Problems, A]
  )(using scope: Scope, outsideTransaction: NotGiven[ReadTx]): Unit =
    scope.scheduled(period, name, Serial.Pause.waiting)(() => Periodic.Attempt.of(tick))

  def retrying[A](period: Duration, admission: Writes.Admission, name: Periodic.Name)(
      tick: => Either[Problems, A]
  )(using scope: Scope, outsideTransaction: NotGiven[ReadTx]): Unit =
    scope.scheduled(period, name, Serial.Pause.waiting)(() =>
      admission.lease() match
        case Left(_)      => Periodic.Attempt.Skipped
        case Right(lease) => Periodic.Attempt.of(lease(tick).flatten)
    )
