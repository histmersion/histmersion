package com.histmersion
package domain.automation.agents

import domain.automation.verified.lifecycle.Tenure
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import java.time.{Duration, Instant}

final case class Lease(name: Lease.Name, owner: Lease.Owner, fence: Lease.Fence, until: Lease.Until) derives CanEqual

object Lease:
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
    case Kept, Gained, Lost, Waiting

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
