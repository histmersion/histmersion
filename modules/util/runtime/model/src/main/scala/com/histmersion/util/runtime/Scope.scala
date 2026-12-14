package com.histmersion
package util.runtime

import domain.kernel.database.ReadTx
import util.database.Writes

import ox.{fork as forked, inScopeRunner, supervised as structured, InScopeRunner, Ox}

import java.time.Duration
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.{Condition, ReentrantLock}

import scala.annotation.tailrec
import scala.caps.SharedCapability
import scala.util.NotGiven

final class Scope private[runtime] (ox: Ox) extends SharedCapability:
  private[runtime] def started[A](body: => A): Fork[A]^{this} = Fork(forked(body)(using ox))

  private[runtime] def dispatcher(): Scope.Dispatcher^ = Scope.Dispatcher(inScopeRunner()(using ox))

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

  def supervised[A](body: Scope ?-> A): A = structured(body(using Scope(summon[Ox])))

  def supervisedWith[A](resource: SharedCapability)(body: (Scope ?-> A)^{resource}): A =
    structured(body(using Scope(summon[Ox])))

  def fork[A](body: => A)(using scope: Scope, outsideTransaction: NotGiven[ReadTx]): Fork[A]^{scope} =
    scope.started(body)

  def every(period: Duration)(tick: => Unit)(using scope: Scope, outsideTransaction: NotGiven[ReadTx]): Unit =
    val waiting = ReentrantLock()
    val _ = scope.started(ticking(period, waiting, waiting.newCondition())(() => tick))

  def every(period: Duration, admission: Writes.Admission)(
      tick: => Unit
  )(using scope: Scope, outsideTransaction: NotGiven[ReadTx]): Unit =
    every(period) {
      admission.lease() match
        case Left(_)      => ()
        case Right(lease) =>
          val _ = lease(tick)
    }

  @tailrec private def ticking(period: Duration, waiting: ReentrantLock, never: Condition)(tick: () => Unit): Unit =
    waiting.lock()
    try
      val _ = never.await(period.toNanos, TimeUnit.NANOSECONDS)
    finally waiting.unlock()
    tick()
    ticking(period, waiting, never)(tick)
