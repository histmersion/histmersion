package com.histmersion
package domain.automation.agents

import domain.automation.verified.lifecycle.Tenure
import domain.kernel.problem.Problems
import kernel.Newtype
import util.database.SharedState
import util.runtime.{Live, Serial}

import io.github.iltotore.iron.constraint.any.Pure

import java.time.{Duration, Instant}

import scala.caps.SharedCapability

final case class Lease(name: Lease.Name, owner: Lease.Owner, fence: Lease.Fence, until: Lease.Until) derives CanEqual

object Lease:
  final class Keeper(
      leases: LeaseService,
      owner: Owner,
      ttl: Live[Ttl],
      grace: Live[Keeper.Grace],
      owned: Keeper.Owned,
      current: SharedState[Option[Lease]]
  ):
    def this(
        leases: LeaseService,
        owner: Owner,
        ttl: Ttl,
        grace: Keeper.Grace,
        owned: Keeper.Owned,
        current: SharedState[Option[Lease]]
    ) =
      this(leases, owner, Live.fixed(ttl), Live.fixed(grace), owned, current)

    private val serial = Serial()
    private val stopping = SharedState(initial = false)
    private val currentOwner = SharedState(owner)

    def poll(): Either[Problems, Change] = serial {
      val polled = claimed()
      if polled.isLeft && stopping.get() then
        current.get().map(leases.release).collect { case Left(problems) => problems } match
          case Some(failed) => polled.left.map(_.concat(failed))
          case None         => polled
      else polled
    }

    private def claimed(): Either[Problems, Change] =
      val stopped = if stopping.get() then stop() else Right(())
      stopped.flatMap { _ =>
        RunSupervisor.contained(leases.claim(Name.agents, currentOwner.get(), ttl.current)) match
          case Left(problems)               => stop().flatMap(_ => Left(problems))
          case Right(Standing.Elsewhere(_)) =>
            val change = if current.get().isDefined then Change.Lost else Change.Waiting
            stop().map(_ => change)
          case Right(Standing.Taken(lease))   => adopt(lease).map(_ => Change.Gained)
          case Right(Standing.Renewed(lease)) =>
            if current.get().exists(previous => previous.owner == lease.owner && previous.fence == lease.fence) then
              owned.holding match
                case Keeper.Holding.Held =>
                  current.set(Some(lease))
                  Right(Change.Kept)
                case Keeper.Holding.Idle => adopt(lease).map(_ => Change.Recovered)
            else adopt(lease).map(_ => Change.Gained)
      }

    def restored(): Either[Problems, Lease] = restored(currentOwner.get())

    def restored(replacement: Owner): Either[Problems, Lease] = serial {
      for
        _ <- stop()
        lease <- leases.takeOver(Name.agents, replacement, ttl.current)
        _ = currentOwner.set(replacement)
        _ <- adopt(lease)
      yield lease
    }

    def close(): Either[Problems, Unit] = serial {
      val before = current.get()
      stop().flatMap(_ => before.fold[Either[Problems, Unit]](Right(()))(lease => leases.release(lease).map(_ => ())))
    }

    private def stop(): Either[Problems, Unit] =
      if current.get().isDefined then
        stopping.set(value = true)
        owned.stop(grace.current).map { _ =>
          current.set(None)
          stopping.set(value = false)
        }
      else Right(())

    private def adopt(lease: Lease): Either[Problems, Unit] =
      for
        _ <- stop()
        _ <- owned.reconcile(lease)
        _ <- leases.fenced(lease)(Right(()))
        _ = current.set(Some(lease))
        _ <- owned.resume(lease) match
          case Right(())      => Right(())
          case Left(problems) => stop().flatMap(_ => Left(problems))
      yield ()

  object Keeper:
    type Grace = Grace.T
    object Grace extends Newtype[Duration, Pure]:
      def of(duration: Duration): Grace = carry(duration)
      private[agents] def duration(grace: Grace): Duration = unwrap(grace)

    enum Holding derives CanEqual:
      case Held, Idle

    trait Owned extends SharedCapability:
      def stop(grace: Grace): Either[Problems, Unit]
      def reconcile(lease: Lease): Either[Problems, Unit]
      def resume(lease: Lease): Either[Problems, Unit]
      def holding: Holding

  type Name = Name.T
  object Name extends Newtype[String, Pure]:
    def agents: Name = Name("agents")

  type Owner = Owner.T
  object Owner extends Newtype[String, Pure]:
    private[agents] def text(owner: Owner): String = unwrap(owner)
    private[agents] def read(text: String): Owner = carry(text)

  type Fence = Fence.T
  object Fence extends Newtype[Long, Pure]:
    def none: Fence = Fence(0L)
    private[agents] def counted(fence: Fence): BigInt = BigInt(unwrap(fence))
    private[agents] def of(counted: BigInt): Fence = carry(counted.toLong)
    given Ordering[Fence] = Ordering.by(unwrap)

  type Until = Until.T
  object Until extends Newtype[Instant, Pure]:
    private[agents] def at(instant: Instant): Until = carry(instant)
    private[agents] def millis(until: Until): BigInt = BigInt(unwrap(until).toEpochMilli)
    private[agents] def of(millis: BigInt): Until = carry(Instant.ofEpochMilli(millis.toLong))
    private[agents] def instant(until: Until): Instant = unwrap(until)

  type Ttl = Ttl.T
  object Ttl extends Newtype[Long, Pure]:
    def of(duration: Duration): Ttl = carry(duration.toSeconds)
    def seconds(ttl: Ttl): Duration = Duration.ofSeconds(Math.max(0L, unwrap(ttl)))
    private[agents] def millis(ttl: Ttl): BigInt = BigInt(Math.max(0L, unwrap(ttl))) * 1000

  type Held = Held.T
  object Held extends Newtype[String, Pure]:
    def of(owner: Owner, fence: Fence): Held = carry(s"${Owner.text(owner)}#${Fence.counted(fence).toString(10)}")

    def owner(held: Held): Owner =
      val text = unwrap(held)
      Owner.read(fenced(text).fold(text)(_ => text.take(text.lastIndexOf('#'))))

    def fence(held: Held): Fence = fenced(unwrap(held)).fold(Fence.none)(Fence.of)

    private def fenced(text: String): Option[BigInt] =
      val mark = text.lastIndexOf('#')
      Option
        .when(mark >= 0)(text.drop(mark + 1))
        .filter(digits => digits.nonEmpty && digits.length <= 18 && digits.forall(_.isDigit))
        .map(BigInt(_))

  enum Standing derives CanEqual:
    case Renewed(lease: Lease)
    case Taken(lease: Lease)
    case Elsewhere(holder: Lease)

  enum Change derives CanEqual:
    case Kept, Gained, Recovered, Lost, Waiting

  object Change:
    def of(before: Option[Lease], standing: Standing): Change = standing match
      case Standing.Renewed(_)   => Change.Kept
      case Standing.Taken(_)     => Change.Gained
      case Standing.Elsewhere(_) => if before.isDefined then Change.Lost else Change.Waiting

  private[agents] def claimed(current: Option[Lease], name: Name, owner: Owner, now: Instant, ttl: Ttl): Standing =
    val before = current.fold(Tenure.vacant)(lease => tenure(lease, owner))
    val at = BigInt(now.toEpochMilli)
    val span = Ttl.millis(ttl)
    val after = Tenure.claim(tenure = before, holder = me, now = at, ttl = span)
    val lease = Lease(name, owner, Fence.of(after.fence), Until.of(after.until))
    if Tenure.renews(tenure = before, holder = me, now = at, ttl = span) then Standing.Renewed(lease)
    else if Tenure.takes(tenure = before, holder = me, now = at, ttl = span) then Standing.Taken(lease)
    else Standing.Elsewhere(current.getOrElse(Lease(name, Owner(""), Fence.none, Until.at(Instant.EPOCH))))

  private[agents] def acts(current: Option[Lease], lease: Lease, now: Instant): Boolean =
    current.exists(held =>
      Tenure.acts(
        tenure = tenure(held, lease.owner),
        holder = me,
        fence = Fence.counted(lease.fence),
        now = BigInt(now.toEpochMilli)
      )
    )

  private[agents] def released(current: Lease, lease: Lease, now: Instant): Option[Lease] =
    val before = tenure(current, lease.owner)
    val after =
      Tenure.release(tenure = before, holder = me, fence = Fence.counted(lease.fence), now = BigInt(now.toEpochMilli))
    Option.when(after.until != before.until)(Lease(current.name, current.owner, current.fence, Until.of(after.until)))

  private def me: BigInt = BigInt(1)

  private def tenure(lease: Lease, asking: Owner): Tenure =
    Tenure(
      holder = if lease.owner == asking then me else BigInt(2),
      fence = Fence.counted(lease.fence),
      until = Until.millis(lease.until)
    )
