package com.histmersion
package domain.automation.agents

import com.augustnagro.magnum.connect
import com.histmersion.util.database.{Transactor, WritePermit}
import com.histmersion.util.jobs.{Quiescent, Workers}

import javax.sql.DataSource
import com.histmersion.domain.Creator
import com.histmersion.lint.{tolerated, LintRule}

final class AgentLease(
    ds: DataSource,
    ttlSeconds: AgentLease.TtlSeconds,
    val owner: AgentLease.Owner = AgentLease.ownerId(),
    workers: Workers = Workers(WritePermit.Gate())
):

  @volatile private var held = false
  @volatile private var thread: Option[Thread] = None

  private def leaseWrite[A](target: DataSource)(work: com.augustnagro.magnum.DbCon ?=> A): A =
    workers.unit(Transactor(target).write(work))
  @volatile private var stopping = false

  def isHeld: Boolean = held

  def started: Boolean = thread.isDefined

  def claimOn(target: DataSource): Boolean =
    if !started then false
    else
      val ok =
        try leaseWrite(target)(LeaseRepo.claim(AgentLease.Name, owner, ttlSeconds))
        catch
          case e: Exception =>
            scribe.warn(s"agent lease: could not claim it on the new database: ${e.getMessage}")
            false
      held = ok
      ok

  def releaseOn(target: DataSource): Unit =
    if started then
      try leaseWrite(target)(LeaseRepo.release(AgentLease.Name, owner))
      catch case e: Exception => scribe.warn(s"agent lease: could not release it on the old database: ${e.getMessage}")

  def claim(): Boolean =
    val ok =
      try leaseWrite(ds)(LeaseRepo.claim(AgentLease.Name, owner, ttlSeconds))
      catch
        case e: Exception =>
          scribe.warn(s"agent lease: could not claim or renew: ${e.getMessage}")
          false
    if held && !ok then
      scribe.error(s"agent lease: LOST to $holderText — another server may now run agents on this database")
    held = ok
    ok

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def holderText: String =
    try connect(ds)(LeaseRepo.holder(AgentLease.Name)).fold("nobody")((o, until, _) => s"$o until $until")
    catch case _: Exception => "unknown"

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def start(onAcquired: () => Unit): Boolean =
    val first = claim()
    if first then onAcquired()
    else scribe.warn(s"agent lease held by $holderText: this server runs no agents until it is free")
    if thread.isEmpty then
      stopping = false
      val every = math.max(1000L, ttlSeconds.value.toLong * 1000L / 3)
      val t = Thread.ofPlatform().daemon(true).name("histmersion-agent-lease").unstarted { () =>
        var started = first
        try
          while !stopping do
            Thread.sleep(every)
            hold.synchronized(while holding do hold.wait())
            if workers.unit(claim()) && !started then
              started = true
              scribe.info(s"agent lease acquired by $owner: starting the agents")
              onAcquired()
        catch case _: InterruptedException => ()
      }
      thread = Some(t)
      t.start()
    first

  def stop(): Unit =
    stopping = true
    thread.foreach(_.interrupt())
    thread = None
    if held then
      try leaseWrite(ds)(LeaseRepo.release(AgentLease.Name, owner))
      catch case _: Exception => ()
      held = false

  private val hold = Object()
  private var holding = false

  val quiescent: Quiescent = new Quiescent:
    val name: Quiescent.Name = Quiescent.Name("the agent lease's renewal")
    def quiesce(): Unit = hold.synchronized { holding = true }
    def busy: Vector[Quiescent.Busy] = Vector.empty
    def restored()(using WritePermit)(using Creator.New): Unit =
      if started then
        Transactor(ds).write(LeaseRepo.takeOver(AgentLease.Name, owner, ttlSeconds))
        held = true
    def resume(): Unit = hold.synchronized { holding = false; hold.notifyAll() }

  def status: Option[(LeaseRepo.LeaseOwner, LeaseRepo.LeaseExpiry, Boolean, Boolean)] =
    try connect(ds)(LeaseRepo.holder(AgentLease.Name)).map((o, u, expired) => (o, u, expired, o == owner))
    catch case _: Exception => None

object AgentLease:
  export LeaseRepo.{LeaseOwner as Owner, TtlSeconds}

  val Name: LeaseRepo.LeaseName = LeaseRepo.LeaseName("agents")

  def ownerId(): LeaseRepo.LeaseOwner =
    val host = try java.net.InetAddress.getLocalHost.getHostName
    catch case _: Exception => "localhost"
    Owner.ofProcess(host, ProcessHandle.current().pid())
