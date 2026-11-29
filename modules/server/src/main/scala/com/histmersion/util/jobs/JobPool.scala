package com.histmersion
package util.jobs
import com.histmersion.util.problem.ProblemLog
import com.histmersion.util.problem.{Legacy, Problem}
import com.histmersion.util.log.TraceScope
import com.histmersion.util.database.NewtypeColumns.given

import com.histmersion.util.database.Transactor

import com.histmersion.api.jobs.JobState
import com.histmersion.util.jobs.JobRepo

import javax.sql.DataSource
import java.util.concurrent.LinkedBlockingQueue
import io.github.iltotore.iron.constraint.any.Pure
import scala.util.control.NonFatal
import com.histmersion.util.database.WritePermit
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.Prefix, "pending G9 (namespaces, not prefixes)")
final class JobPool(
    ds: DataSource,
    parallelism: JobPool.Parallelism,
    run: Job.Id => WritePermit ?=> Unit,
    workers: Workers,
    pins: Pinning = Pinning.none
):

  final private case class Queued(id: Job.Id, work: Carried[Unit])

  private val queue = LinkedBlockingQueue[Queued]()

  private val held = java.util.concurrent.ConcurrentHashMap.newKeySet[Job.Id]()

  /** The thread hosting the Ox scope. A `var` because the pool is started by the composition root AFTER construction
    * (no side effects in initialisers) and stopped by tests.
    */
  private var scope: Option[Thread] = None

  private val gate = Object()
  private var paused = false

  def pause(): Unit = gate.synchronized { paused = true }

  def resume(): Unit = gate.synchronized { paused = false; gate.notifyAll() }

  def isPaused: Boolean = gate.synchronized(paused)

  private val active = java.util.concurrent.ConcurrentHashMap.newKeySet[Job.Id]()

  def running: Vector[Job.Id] =
    import scala.jdk.CollectionConverters.*
    active.asScala.toVector.sorted

  def restored(cause: Problem)(using WritePermit): RowCount =
    Iterator.continually(queue.poll()).takeWhile(_ != null).foreach(_.work.drop())
    held.clear()
    Transactor(ds).write(JobRepo.failInterrupted(Nil, cause))

  private def awaitResume(): Unit = gate.synchronized(while paused do gate.wait())

  def start()(using WritePermit): RowCount =
    import scala.jdk.CollectionConverters.*
    val interrupted = Transactor(ds).write(JobRepo.failInterrupted(held.asScala.toList))
    if scope.isEmpty then
      val t = Thread.ofPlatform().daemon(true).name("histmersion-jobs").unstarted(() => pool())
      scope = Some(t)
      t.start()
    interrupted

  def submit(jobId: Job.Id): Unit =
    val _ = held.add(jobId)
    queue.put(
      Queued(
        jobId,
        pins.carry(workers.unit {
          try runOne(jobId)
          finally { val _ = held.remove(jobId) }
        })
      )
    )

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def runOne(id: Job.Id)(using WritePermit): Unit =
    try TraceScope.resumed(Transactor(ds).read(JobRepo.traceOf(id)))(run(id))
    catch
      case e: InterruptedException => throw e
      // a worker must outlive one bad job, a deep recursion included (its stack is unwound here): record the failure
      // and take the next id
      case e @ (NonFatal(_) | _: StackOverflowError) =>
        val failed = Transactor(ds).write(
          JobRepo.transition(
            id,
            JobState.Running,
            JobState.Failed,
            error = Some(ProblemLog.unexpected(e, Problem.Where(s"job $id")).toNonEmpty)
          )
        )
        if failed.isEmpty then scribe.warn(s"job $id failed, but its row was no longer running: left as it is")

  def stop(): Unit =
    Iterator.continually(queue.poll()).takeWhile(_ != null).foreach { q => q.work.drop(); val _ = held.remove(q.id) }
    scope.foreach(_.interrupt())
    scope = None

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def queued: JobPool.QueueDepth = JobPool.QueueDepth(queue.size)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def pool(): Unit =
    try
      ox.supervised {
        (1 to math.max(1, parallelism.value)).foreach { _ =>
          val _ = ox.forkUser(worker())
        }
        ()
      }
    catch
      case _: InterruptedException => ()
      case NonFatal(e)             => scribe.error(s"job pool died: ${e.getMessage}", e)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def worker(): Unit =
    var running = true
    while running do
      try
        val q = queue.take()
        awaitResume()
        if !held.contains(q.id) then q.work.drop()
        else
          val _ = active.add(q.id)
          try workers.unit(q.work.run())
          catch
            case e: InterruptedException => throw e
            case NonFatal(e) => scribe.error(s"job ${q.id}: recording its failure failed: ${e.getMessage}", e)
          finally { val _ = active.remove(q.id) }
      catch case _: InterruptedException => running = false

object JobPool:
  type QueueDepth = QueueDepth.T
  object QueueDepth extends Newtype[Int, Pure]
  type Parallelism = Parallelism.T
  object Parallelism extends Newtype[Int, Pure]
