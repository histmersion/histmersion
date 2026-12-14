package com.histmersion
package util.data.backup

import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import kernel.boundary.faults.Faults
import util.nonempty.NonEmptyVector
import util.runtime.{Serial, Signal}

import java.time.{Clock, Duration}
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.{AtomicBoolean, AtomicReference}

import scala.caps.SharedCapability

final class BackupJobs(service: BackupService, clock: Clock) extends Backup.Activity:
  private val admission = Serial()
  private val waiting = LinkedBlockingQueue[BackupJobs.Work]()
  private val active = AtomicReference(Option.empty[BackupJobs.Active])
  private val stopped = AtomicBoolean(false)

  def start(now: Backup.Time, keep: Backup.Keep, waitForRequest: Duration)(using
      Granted.SettingsWrite
  ): Either[Problems, Backup.Status] =
    val admitted = admission {
      if stopped.get() then Left(NonEmptyVector.one(Backup.Refused.Interrupted))
      else
        active.get() match
          case Some(current) if current.result.value.isEmpty => Right(current)
          case _                                             =>
            service.prepare(now, keep).map { prepared =>
              val result = Signal[Either[Problems, Backup.Result]]()
              val current = BackupJobs.Active(prepared.file, now, result, clock)
              active.set(Some(current))
              val _ = waiting.add(BackupJobs.Work(prepared, result))
              current
            }
    }
    admitted.map { current =>
      val _ = current.result.await(waitForRequest)
      current.status
    }

  def status()(using granted: Granted.SettingsRead): Option[Backup.Status] =
    val _ = granted
    active.get().map(_.status)

  def run(): Unit =
    try
      while true do
        val work = waiting.take()
        val result = Faults.last(work.prepared.run()) { _ =>
          val interrupted = Left(NonEmptyVector.one(Backup.Refused.Interrupted))
          work.result.complete(interrupted)
          interrupted
        }
        work.result.complete(result)
    finally
      admission {
        stopped.set(true)
        var next = Option(waiting.poll())
        while next.nonEmpty do
          next.foreach { work =>
            work.prepared.cancel()
            work.result.complete(Left(NonEmptyVector.one(Backup.Refused.Interrupted)))
          }
          next = Option(waiting.poll())
      }

object BackupJobs:
  final private class Work(
      private[backup] val prepared: Backup.Prepared,
      private[backup] val result: Signal[Either[Problems, Backup.Result]]
  ) extends SharedCapability

  final private case class Active(
      file: Backup.File,
      since: Backup.Time,
      result: Signal[Either[Problems, Backup.Result]],
      clock: Clock
  ):
    def status: Backup.Status =
      result.value match
        case None                 => Backup.Status.Running(file, since)
        case Some(Right(created)) => Backup.Status.Done(created)
        case Some(Left(problems)) =>
          Backup.Status.Failed(
            file,
            Backup.Elapsed.of(Duration.between(Backup.Time.instant(since), clock.instant())),
            problems
          )
