package com.histmersion
package util.runtime

import domain.kernel.problem.Problems
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import java.time.Duration
import java.util.concurrent.atomic.AtomicReference

import scala.caps.SharedCapability
import scala.util.control.NonFatal

final class Periodic private[runtime] (
    period: Duration,
    name: Periodic.Name,
    pause: Serial.Pause
):
  private val current = AtomicReference(
    Periodic.Status(
      name,
      failures = Periodic.Failures.zero,
      lastFailure = None,
      reportingFailure = None,
      retryIn = period
    )
  )

  def status: Periodic.Status = current.get()

  private[runtime] def run(tick: () => Periodic.Attempt, report: Periodic.Report): Unit =
    while !Thread.currentThread().isInterrupted do
      pause.await(status.retryIn)
      if !Thread.currentThread().isInterrupted then
        try
          tick() match
            case Periodic.Attempt.Completed =>
              current.set(
                Periodic.Status(
                  name,
                  failures = Periodic.Failures.zero,
                  lastFailure = None,
                  reportingFailure = None,
                  retryIn = period
                )
              )
            case Periodic.Attempt.Skipped           => ()
            case Periodic.Attempt.Refused(problems) => failed(Periodic.Failure.Refused(problems), report)
        catch case NonFatal(failure) => failed(Periodic.Failure.Thrown(failure), report)

  private def failed(failure: Periodic.Failure, report: Periodic.Report): Unit =
    val before = status
    val next = Periodic.Status(
      name,
      failures = before.failures.incremented,
      lastFailure = Some(failure),
      reportingFailure = None,
      retryIn = Periodic.backoff(period = period, previous = before.retryIn)
    )
    current.set(next)
    try report.failed(next)
    catch
      case NonFatal(reportFailure) =>
        current.set(Periodic.Status(next.name, next.failures, next.lastFailure, Some(reportFailure), next.retryIn))

object Periodic:
  type Name = Name.T
  object Name extends Newtype[String, Pure]

  type Failures = Failures.T
  object Failures extends Newtype[Int, Pure]:
    private[runtime] def zero: Failures = carry(0)

    extension (failures: Failures)
      private[runtime] def incremented: Failures = carry(unwrap(failures) + 1)
      private[runtime] def number: Int = unwrap(failures)

  enum Attempt:
    case Completed, Skipped
    case Refused(problems: Problems)

  object Attempt:
    private[runtime] def of[A](result: Either[Problems, A]): Attempt = result match
      case Right(_)       => Completed
      case Left(problems) => Refused(problems)

  enum Failure:
    case Thrown(cause: Throwable)
    case Refused(problems: Problems)

  final case class Status(
      name: Name,
      failures: Failures,
      lastFailure: Option[Failure],
      reportingFailure: Option[Throwable],
      retryIn: Duration
  )

  trait Report extends SharedCapability:
    def failed(status: Status): Unit

  object Report:
    def none: Report = new Report:
      def failed(status: Status): Unit = ()

  final class Monitor(private[runtime] val report: Report = Report.none) extends SharedCapability:
    private val scheduled: AtomicReference[Vector[Periodic]] = AtomicReference(Vector.empty)

    def statuses: Vector[Status] = scheduled.get().map(_.status)

    private[runtime] def task(period: Duration, name: Name, pause: Serial.Pause): Periodic =
      val task = Periodic(period, name, pause)
      val _ = scheduled.updateAndGet(_ :+ task)
      task

  private[runtime] def backoff(period: Duration, previous: Duration): Duration =
    val ceiling = period.multipliedBy(32L)
    if previous.compareTo(ceiling.dividedBy(2L)) >= 0 then ceiling else previous.multipliedBy(2L)
