package com.histmersion
package domain.automation.autopilot

import domain.automation.verified.autopilot.{AutoDecision, Drain}
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

final case class AutoDecisions(
    mode: AutoDecisions.Mode,
    perDay: AutoDecisions.Count,
    share: AutoDecisions.Share,
    ceiling: AutoDecisions.Count
):
  def cap(backlog: AutoDecisions.Count): AutoDecisions.Count =
    AutoDecisions.Count.of(
      AutoDecision.scaledCap(
        base = AutoDecisions.Count.counted(perDay),
        backlog = AutoDecisions.Count.counted(backlog),
        shareNumerator = AutoDecisions.Share.perMille(share),
        shareDenominator = BigInt(1000),
        ceiling = AutoDecisions.Count.counted(ceiling)
      )
    )

  def verdict(
      authority: AutoDecisions.Authority,
      drain: AutoDecisions.Drainage,
      decidedToday: AutoDecisions.Count,
      backlog: AutoDecisions.Count
  ): AutoDecisions.Verdict =
    val limit = cap(backlog)
    val manual = mode == AutoDecisions.Mode.Manual
    val held = authority == AutoDecisions.Authority.Held
    val draining = !Drain.admits(AutoDecisions.Drainage.proved(drain))
    if AutoDecision.decides(
        manual = manual,
        authority = held,
        draining = draining,
        decidedToday = AutoDecisions.Count.counted(decidedToday),
        cap = AutoDecisions.Count.counted(limit)
      )
    then AutoDecisions.Verdict.Decide
    else if manual then AutoDecisions.Verdict.Leave(AutoDecisions.Reason.Manual)
    else if !held then AutoDecisions.Verdict.Leave(AutoDecisions.Reason.NoAuthority)
    else if draining then AutoDecisions.Verdict.Leave(AutoDecisions.Reason.Draining)
    else AutoDecisions.Verdict.Leave(AutoDecisions.Reason.CapReached(limit))

object AutoDecisions:
  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    private[autopilot] def counted(count: Count): BigInt = BigInt(unwrap(count))
    private[autopilot] def of(count: BigInt): Count = carry(count.max(BigInt(0)).min(BigInt(Int.MaxValue)).toInt)

  type Share = Share.T
  object Share extends Newtype[Int, Pure]:
    private[autopilot] def perMille(share: Share): BigInt = BigInt(unwrap(share))

  enum Mode derives CanEqual:
    case Manual, Automatic

  enum Authority derives CanEqual:
    case Held, Missing

  enum Reason derives CanEqual:
    case Manual
    case NoAuthority
    case Draining
    case CapReached(cap: Count)

  enum Verdict derives CanEqual:
    case Decide
    case Leave(reason: Reason)

  enum Drainage derives CanEqual:
    case Working
    case Draining
    case Drained

  object Drainage:
    private[autopilot] def proved(drain: Drainage): Drain = drain match
      case Working  => Drain(draining = false, drained = false)
      case Draining => Drain(draining = true, drained = false)
      case Drained  => Drain(draining = true, drained = true)

    def after(drain: Drainage, queued: Count, running: Count): Drainage =
      val next = Drain.after(proved(drain), queued = Count.counted(queued), running = Count.counted(running))
      if !next.draining then Working else if next.drained then Drained else Draining
