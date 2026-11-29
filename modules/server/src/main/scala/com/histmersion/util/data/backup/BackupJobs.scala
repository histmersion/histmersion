package com.histmersion
package util.data.backup
import com.histmersion.util.problem.{Legacy, Problem}

import com.histmersion.util.jobs.{Quiescent, WorkCarrier, Workers}
import com.histmersion.util.database.WritePermit

import java.time.Instant
import java.util.concurrent.{CompletableFuture, TimeoutException, TimeUnit}
import java.util.concurrent.atomic.AtomicReference
import com.histmersion.api.Api
import com.histmersion.api.backup.Backup
import com.histmersion.lint.{tolerated, LintRule}

final class BackupJobs(
    service: BackupService,
    waitSeconds: => Int,
    pins: WorkCarrier = WorkCarrier.none,
    workers: Workers = Workers(WritePermit.Gate())
):

  final private case class Job(
      file: PreparedBackup.File,
      started: Long,
      result: CompletableFuture[Either[Api.Error, Backup.Result]]
  )
  private val current = AtomicReference[Option[Job]](None)

  def running: Boolean = current.get().exists(!_.result.isDone)

  @tolerated(LintRule.G60FromString, "pending G60 (problems built from cases, not text)")
  def start(now: Instant): Either[Api.Error, Backup.Status] =
    val job = current.get() match
      case Some(j) if !j.result.isDone => Right(j)
      case _                           =>
        service.prepare(now).map { p =>
          val f = CompletableFuture[Either[Api.Error, Backup.Result]]()
          val j = Job(p.file, System.nanoTime(), f)
          current.set(Some(j))
          val work = pins.carryWork { () =>
            val _ = f.complete(
              scala.util
                .Try(p.run())
                .toEither
                .left
                .map(e => Api.Error(Problem.Unclassified(Legacy.Text(s"backup crashed: ${e.getMessage}"))))
                .flatten
            )
          }
          workers.detached(Quiescent.Name("backup"))(() => work())
          j
        }
    job.map { j =>
      try { val _ = j.result.get(math.max(0, waitSeconds).toLong, TimeUnit.SECONDS) }
      catch case _: TimeoutException => ()
      statusOf(j)
    }

  def status: Option[Backup.Status] = current.get().map(statusOf)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def statusOf(j: Job): Backup.Status =
    val elapsed = Backup.Result.DurationMs((System.nanoTime() - j.started) / 1000000L)
    if !j.result.isDone then Backup.Status.running(Backup.Status.RunningFile(j.file.value), elapsed)
    else
      j.result.get() match
        case Right(r) => Backup.Status.done(r)
        case Left(e)  =>
          Backup.Status.failed(Backup.Status.FailedFile(j.file.value), elapsed, e.problems)
