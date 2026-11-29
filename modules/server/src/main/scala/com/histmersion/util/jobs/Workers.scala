package com.histmersion
package util.jobs

import com.histmersion.util.database.WritePermit
import com.histmersion.util.problem.{Problem, ProblemLog}

import java.util.concurrent.{ConcurrentHashMap, CopyOnWriteArrayList}
import java.util.concurrent.atomic.AtomicLong
import scala.concurrent.duration.Deadline
import scala.jdk.CollectionConverters.*
import scala.util.control.NonFatal
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.domain.Creator
import com.histmersion.lint.{tolerated, LintRule}

final class Workers(gate: WritePermit.Gate):
  private val registered = CopyOnWriteArrayList[Quiescent]()
  private val running = ConcurrentHashMap[Workers.Ticket, Quiescent.Busy]()
  private val tickets = AtomicLong(0L)

  private val oneShots: Quiescent = new Quiescent:
    val name: Quiescent.Name = Quiescent.Name("work started once")
    def quiesce(): Unit = ()
    def busy: Vector[Quiescent.Busy] = running.values.asScala.toVector.sorted
    def restored()(using WritePermit)(using Creator.New): Unit = ()
    def resume(): Unit = ()

  registered.add(oneShots)

  def register(worker: Quiescent): Unit = registered.add(worker)

  def names: List[Quiescent.Name] = registered.asScala.toList.map(_.name)

  def unit[A](work: WritePermit ?=> A): A = gate.unit(work)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def detached(name: Quiescent.Name)(work: () => WritePermit ?=> Unit): Unit =
    val ticket = Workers.Ticket(tickets.incrementAndGet())
    val _ = running.put(ticket, Quiescent.Busy(s"$name"))
    val _ = Thread
      .ofPlatform()
      .daemon(true)
      .name(s"histmersion-$name")
      .start { () =>
        try gate.unit(work())
        finally { val _ = running.remove(ticket) }
      }

  def quiesceAll(): Unit = each(Problem.Where("quiescing"))(_.quiesce())

  def busy: Vector[(Quiescent.Name, Quiescent.Busy)] =
    registered.asScala.toVector.flatMap(w => w.busy.map(w.name -> _))

  def awaitRest(deadline: Deadline): Vector[(Quiescent.Name, Quiescent.Busy)] =
    while busy.nonEmpty && deadline.hasTimeLeft() do Thread.sleep(Workers.RestPollMs)
    busy

  def reconcileAll()(using WritePermit)(using Creator.New): List[Problem] =
    each(Problem.Where("reconciling with the restored database"))(_.restored())

  def resumeAll(): Unit = each(Problem.Where("resuming"))(_.resume())

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def each(step: Problem.Where)(f: Quiescent => Unit): List[Problem] =
    registered.asScala.toList.flatMap { w =>
      try
        f(w)
        None
      catch case NonFatal(e) => Some(ProblemLog.unexpected(e, Problem.Where(s"$step ${w.name}")))
    }

object Workers:
  type Ticket = Ticket.T
  object Ticket extends Newtype[Long, Pure]

  private val RestPollMs = 20L
