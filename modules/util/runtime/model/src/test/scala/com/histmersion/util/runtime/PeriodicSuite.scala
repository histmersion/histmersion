package com.histmersion
package util.runtime

import util.database.DatabaseProblem
import util.nonempty.NonEmptyVector

import munit.FunSuite

import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

final class PeriodicSuite extends FunSuite:
  private def interrupted(work: => Unit): Unit =
    var stopped = false
    try work
    catch case _: InterruptedException => stopped = true
    assert(stopped, "the interruption did not leave the loop")

  test("failures back off to a cap and success resets the next tick to the normal period"):
    val period = Duration.ofSeconds(1L)
    val waits = AtomicReference(Vector.empty[Duration])
    val failures = AtomicReference(Vector.empty[Periodic.Status])
    val report = new Periodic.Report:
      def failed(status: Periodic.Status): Unit =
        val _ = failures.updateAndGet(_ :+ status)
    val monitor = Periodic.Monitor(report)
    val pause = new Serial.Pause:
      def await(duration: Duration): Unit =
        if waits.get().size == 9 then throw InterruptedException()
        val _ = waits.updateAndGet(_ :+ duration)
    val task = monitor.task(period, Periodic.Name("probe"), pause)
    var attempts = 0
    interrupted {
      task.run(
        () =>
          attempts += 1
          if attempts <= 7 then throw IllegalStateException("tick failed")
          Periodic.Attempt.Completed
        ,
        report
      )
    }
    assertEquals(waits.get(), Vector(1L, 2L, 4L, 8L, 16L, 32L, 32L, 32L, 1L).map(Duration.ofSeconds))
    assertEquals(failures.get().map(_.failures.number), (1 to 7).toVector)
    assert(
      failures
        .get()
        .forall(_.lastFailure.exists {
          case Periodic.Failure.Thrown(_: IllegalStateException)        => true
          case Periodic.Failure.Thrown(_) | Periodic.Failure.Refused(_) => false
        })
    )
    assertEquals(monitor.statuses.map(_.failures.number), Vector(0))
    assert(monitor.statuses.forall(_.lastFailure.isEmpty))

  test("a failing failure reporter cannot terminate a periodic task"):
    val report = new Periodic.Report:
      def failed(status: Periodic.Status): Unit = throw IllegalArgumentException("report failed")
    val monitor = Periodic.Monitor(report)
    val waits = AtomicInteger()
    val pause = new Serial.Pause:
      def await(duration: Duration): Unit =
        if waits.incrementAndGet() == 2 then throw InterruptedException()
    val task = monitor.task(Duration.ofSeconds(1L), Periodic.Name("probe"), pause)
    val failure = IllegalStateException("tick failed")
    interrupted(task.run(() => throw failure, report))
    assertEquals(task.status.reportingFailure.map(_.getMessage), Some("report failed"))
    assertEquals(task.status.failures.number, 1)

  test("interrupts escape without being retried or reported as tick failures"):
    val monitor = Periodic.Monitor()
    val pause = new Serial.Pause:
      def await(duration: Duration): Unit = ()
    val task = monitor.task(Duration.ofSeconds(1L), Periodic.Name("probe"), pause)
    interrupted(task.run(() => throw InterruptedException(), Periodic.Report.none))
    assert(task.status.lastFailure.isEmpty)

  test("typed failures back off and a skipped admission preserves the failed health until a successful tick"):
    val failure = NonEmptyVector.one(DatabaseProblem.Fenced)
    val waits = AtomicReference(Vector.empty[Duration])
    val pause = new Serial.Pause:
      def await(duration: Duration): Unit =
        if waits.get().size == 4 then throw InterruptedException()
        val _ = waits.updateAndGet(_ :+ duration)
    val monitor = Periodic.Monitor()
    val task = monitor.task(Duration.ofSeconds(1L), Periodic.Name("probe"), pause)
    var attempts = 0
    interrupted {
      task.run(
        () =>
          attempts += 1
          attempts match
            case 1 => Periodic.Attempt.of(Left(failure))
            case 2 => Periodic.Attempt.Skipped
            case _ => Periodic.Attempt.Completed
        ,
        Periodic.Report.none
      )
    }
    assertEquals(waits.get(), Vector(1L, 2L, 2L, 1L).map(Duration.ofSeconds))
    assert(task.status.lastFailure.isEmpty)

  test("Scope.every survives a failed tick and shutdown interrupts its wait"):
    val attempts = AtomicInteger()
    val retried = CountDownLatch(1)
    val monitor = Periodic.Monitor()
    Scope.supervisedWith(monitor, monitor) {
      Scope.every(Duration.ofMillis(1L)) {
        if attempts.incrementAndGet() == 1 then throw IllegalStateException("tick failed")
        retried.countDown()
      }
      assert(retried.await(10L, TimeUnit.SECONDS))
    }
    assert(attempts.get() >= 2)
