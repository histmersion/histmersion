package com.histmersion
package util.database

import com.histmersion.util.database.WritePermit.{Gate, Kind}
import com.histmersion.util.problem.{Problem, Raised}

import java.io.PrintWriter
import java.sql.Connection
import java.util.concurrent.locks.ReentrantLock
import java.util.logging.Logger
import javax.sql.DataSource
import scala.concurrent.duration.Deadline
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

/** The right to write to the database for the extent of one block. Only a [[WritePermit.Gate]] issues one: every write
  * transaction ([[Transactor.write]], [[Transactor.writeAutocommit]]) takes one, so a write cannot be opened without
  * one (a compile error), and so it runs either
  *   - inside an operation a restore waits for (a [[WritePermit.Kind.Operation]] permit: [[WritePermit.Gate.permit]],
  *     the maintenance gate's `guard`), or
  *   - inside a unit of a registered worker (a [[WritePermit.Kind.Worker]] permit: [[WritePermit.Gate.unit]]), which a
  *     restore quiesces, waits for (bounded) and fences off: each write through it is refused once the restore holds
  *     the database, and for good when the unit began before it.
  *
  * A permit lives as long as the block it was issued for. Kept past it (captured by a thread that outlives the block),
  * it no longer writes: [[Transactor.write]] refuses a permit whose block has ended.
  */
final class WritePermit private (gate: Gate, val kind: Kind):
  @volatile private var open = true

  def live: Boolean = open

  private[database] def require(): Unit =
    if !open then throw IllegalStateException("a write permit was used after the block it was issued for ended")
    if kind == Kind.Worker then gate.admit()

  private[WritePermit] def end(): Unit = open = false

object WritePermit:

  enum Kind derives CanEqual:
    case Operation

    case Worker

    case Standing

  private[database] def standing(): WritePermit = new WritePermit(Gate(), Kind.Standing)

  enum Refusal derives CanEqual:
    case Restoring

    case Stale

    def problem: Problem = this match
      case Restoring => Problem.Conflict.Busy(Problem.Conflict.Activity.Restore)
      case Stale     => Problem.Run.Restored

  enum Stage derives CanEqual:
    case Open

    case Draining

    case Closed

  type Epoch = Epoch.T
  object Epoch extends Newtype[Long, Pure]:
    extension (e: Epoch)
      def before(other: Epoch): Boolean = e.value < other.value
      def next: Epoch = Epoch(e.value + 1)

  type Outstanding = Outstanding.T
  object Outstanding extends Newtype[Int, Pure]:
    extension (o: Outstanding) def none: Boolean = o.value == 0

  final class Gate:
    private val lock = ReentrantLock()
    private val changed = lock.newCondition()
    @volatile private var stage: Stage = Stage.Open
    @volatile private var holder: Option[Thread] = None
    @volatile private var epoch: Epoch = Epoch(0L)
    private var outstanding = 0
    private val current = ThreadLocal.withInitial[Option[WritePermit]](() => None)
    private val stamped = new InheritableThreadLocal[Option[Epoch]]:
      override def initialValue(): Option[Epoch] = None
    private val gated = java.util.concurrent.CopyOnWriteArrayList[DataSource]()

    def active: Boolean = stage != Stage.Open

    def stageNow: Stage = stage

    def epochNow: Epoch = epoch

    def permit[A](work: WritePermit ?=> A): Either[Refusal, A] =
      val outer = current.get()
      outer.filter(_.live) match
        case Some(_) if stale => Left(Refusal.Stale)
        case Some(own)        => Right(work(using own))
        case None             =>
          enter() match
            case Left(refused) => Left(refused)
            case Right(p)      =>
              current.set(Some(p))
              try Right(work(using p))
              finally
                current.set(outer)
                leave(p)

    private def enter(): Either[Refusal, WritePermit] =
      lock.lock()
      try
        if stale then Left(Refusal.Stale)
        else if stage != Stage.Open then Left(Refusal.Restoring)
        else
          outstanding += 1
          Right(new WritePermit(this, Kind.Operation))
      finally lock.unlock()

    def writing[A](work: WritePermit ?=> A): A =
      permit(work).fold(refused => throw Raised(refused.problem), identity)

    private def leave(p: WritePermit): Unit =
      p.end()
      lock.lock()
      try
        outstanding -= 1
        changed.signalAll()
      finally lock.unlock()

    def holding[A](work: WritePermit ?=> A): A =
      if !holder.contains(Thread.currentThread()) then
        throw IllegalStateException("only the thread of the restore holding the gate writes through its permit")
      val p = new WritePermit(this, Kind.Worker)
      try work(using p)
      finally p.end()

    def unit[A](work: WritePermit ?=> A): A =
      val outer = current.get()
      def run(): A = outer.filter(_.live) match
        case Some(own) => work(using own)
        case None      =>
          val p = new WritePermit(this, Kind.Worker)
          current.set(Some(p))
          try work(using p)
          finally
            current.set(outer)
            p.end()
      if stamped.get().isDefined then run()
      else
        stamped.set(Some(epoch))
        try run()
        finally stamped.remove()

    def stale: Boolean = stamped.get().exists(_.before(epoch)) && !holding

    private def holding: Boolean = holder.contains(Thread.currentThread())

    def admit(): Unit =
      if stage == Stage.Closed && !holding then throw Raised(Refusal.Restoring.problem)
      if stale then throw Raised(Refusal.Stale.problem)

    def dataSource(ds: DataSource): DataSource =
      val g = Gated(ds)
      val _ = gated.add(g)
      g

    def lent: Db.ActiveConnections =
      import scala.jdk.CollectionConverters.*
      Db.ActiveConnections.total(gated.asScala.map(Db.activeConnections))

    def drain(): Boolean =
      lock.lock()
      try
        if stage != Stage.Open then false
        else
          stage = Stage.Draining
          holder = Some(Thread.currentThread())
          true
      finally lock.unlock()

    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    def awaitPermits(deadline: Deadline): Outstanding =
      val own = if current.get().exists(p => p.live && p.kind == Kind.Operation) then 1 else 0
      lock.lock()
      try
        while outstanding > own && deadline.hasTimeLeft() do
          val _ = changed.awaitNanos(math.max(1L, deadline.timeLeft.toNanos))
        Outstanding(outstanding - own)
      finally lock.unlock()

    def close(): Unit =
      lock.lock()
      try stage = Stage.Closed
      finally lock.unlock()

    def fence(): Unit =
      lock.lock()
      try epoch = epoch.next
      finally lock.unlock()

    def awaitIdle(deadline: Deadline): Db.ActiveConnections =
      while !lent.none && deadline.hasTimeLeft() do Thread.sleep(IdlePollMs)
      lent

    def reopen(): Unit =
      lock.lock()
      try
        stage = Stage.Open
        holder = None
        changed.signalAll()
      finally lock.unlock()

    final private class Gated(ds: DataSource) extends DataSource:
      def getConnection(): Connection =
        admit()
        ds.getConnection()
      def getConnection(username: String, password: String): Connection =
        admit()
        ds.getConnection(username, password)
      def getLogWriter: PrintWriter = ds.getLogWriter
      def setLogWriter(out: PrintWriter): Unit = ds.setLogWriter(out)
      def setLoginTimeout(seconds: Int): Unit = ds.setLoginTimeout(seconds)
      def getLoginTimeout: Int = ds.getLoginTimeout
      def getParentLogger: Logger = ds.getParentLogger
      def unwrap[T](iface: Class[T]): T = if iface.isInstance(this) then iface.cast(this) else ds.unwrap(iface)
      def isWrapperFor(iface: Class[?]): Boolean = iface.isInstance(this) || ds.isWrapperFor(iface)
      override def toString = s"Gated($ds)"

  private val IdlePollMs = 20L
