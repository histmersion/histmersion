package com.histmersion
package domain.automation.models

import domain.automation.verified.spending.Tally
import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import kernel.Newtype
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure

import java.util.concurrent.atomic.AtomicReference

import scala.annotation.tailrec

final class Admissions private (ledger: AtomicReference[Admissions.Ledger]):
  import Admissions.*

  def reserve(claims: Vector[Claim], now: Spend.At): Either[Problems, Reservation] =
    changed(ledger =>
      ledger.ready match
        case Left(problems) => (ledger, Left(problems))
        case Right(_)       => ledger.reserving(claims, now)
    )

  def ready: Either[Problems, Unit] = ledger.get().ready

  def invalidate(): Unit = changed(ledger => (ledger.invalidated, ()))

  def replace(caps: Vector[Cap], history: Vector[Entry]): Unit =
    changed(ledger => (ledger.replaced(caps, history), ()))

  def settle(reservation: Reservation, actual: Map[Cap.Key, Units], now: Spend.At): Settled =
    changed(ledger => ledger.settling(reservation, actual, now))

  def release(reservation: Reservation, now: Spend.At): Settled =
    settle(reservation, reservation.claims.map(claim => claim.cap -> Units.none).toMap, now)

  def configure(caps: Vector[Cap]): Unit =
    changed(ledger => (ledger.configured(caps), ()))

  def include(caps: Vector[Cap]): Unit =
    changed(ledger => (ledger.including(caps), ()))

  def recover(caps: Vector[Cap], history: Vector[Entry]): Unit =
    changed(ledger => (ledger.recovered(caps, history), ()))

  def exclude(keys: Vector[Cap.Key]): Unit =
    changed(ledger => (ledger.excluding(keys.toSet), ()))

  def standing(now: Spend.At): Vector[Standing] = ledger.get().standing(now)

  def frees(cap: Cap.Key, now: Spend.At): Option[Spend.At] =
    frees(cap, Units.counted(BigInt(1)), now)

  def frees(cap: Cap.Key, bound: Units, now: Spend.At): Option[Spend.At] = ledger.get().frees(cap, bound, now)

  @tailrec private def changed[A](change: Ledger => (Ledger, A)): A =
    val before = ledger.get()
    val (after, answer) = change(before)
    if ledger.compareAndSet(before, after) then answer else changed(change)

object Admissions:
  def of(caps: Vector[Cap], history: Vector[Entry]): Admissions =
    Admissions(AtomicReference(Ledger.of(caps, history)))

  type Units = Units.T
  object Units extends Newtype[BigInt, Pure]:
    def none: Units = carry(BigInt(0))
    def of(measure: Measure, amount: BigDecimal): Units = carry(Measure.units(measure, amount).max(BigInt(0)))
    def tokens(tokens: Usage.Tokens): Units = carry(BigInt(tokens.count).max(BigInt(0)))
    def budget(usage: Usage, weight: ReservingClient.Weight): Units =
      val read = usage.cacheRead.count.max(0L)
      val plain = (usage.input.count - read).max(0L)
      of(
        Measure.Tokens,
        BigDecimal(plain + usage.output.count.max(0L)) + BigDecimal(read) * ReservingClient.Weight.share(weight)
      )
    def usd(usd: Price.Usd): Units = of(Measure.Usd, Price.Usd.amount(usd))
    def cap(measure: Measure, amount: BigDecimal): Units = carry(Measure.whole(measure, amount))
    private[models] def count(units: Units): BigInt = unwrap(units)
    private[models] def counted(count: BigInt): Units = carry(count)

  final case class Cap(key: Cap.Key, measure: Measure, limit: Units, window: Option[Window]) derives CanEqual:
    private[models] def counts(entry: Entry, now: Spend.At): Boolean =
      entry.cap == key && window.forall(window => Spend.At.before(earlier = now, later = window.frees(entry.at)))

  object Cap:
    type Key = Key.T
    object Key extends Newtype[String, Pure]

  enum Bound derives CanEqual:
    case Of(units: Units)
    case Unbounded

  final case class Claim(cap: Cap.Key, bound: Bound) derives CanEqual

  object Claim:
    def merged(claims: Vector[Claim]): Vector[Claim] =
      claims.map(_.cap).distinct.map { cap =>
        val same = claims.filter(_.cap == cap)
        val bounds = same.collect { case Claim(_, Bound.Of(units)) => Units.count(units) }
        if bounds.length < same.length then Claim(cap, Bound.Unbounded)
        else Claim(cap, Bound.Of(Units.counted(bounds.sum)))
      }

  final case class Reservation(id: Reservation.Id, claims: Vector[Reservation.Held]) derives CanEqual

  object Reservation:
    type Id = Id.T
    object Id extends Newtype[Long, Pure]:
      private[models] def first: Id = carry(1L)
      private[models] def next(id: Id): Id = carry(unwrap(id) + 1L)

    final case class Held(cap: Cap.Key, bound: Units) derives CanEqual

  final case class Entry(cap: Cap.Key, at: Spend.At, units: Units) derives CanEqual

  final case class Standing(cap: Cap, settled: Units, reserved: Units, available: Units) derives CanEqual:
    def reach: Reach = if Units.count(available) <= 0 then Reach.Reached else Reach.Under

  enum Reach derives CanEqual:
    case Under, Reached

  enum Settled derives CanEqual:
    case Recorded(released: Units, overran: Vector[Cap.Key])
    case Unknown

  enum Problem extends KernelProblem derives CanEqual:
    case NotRecovered
    case Unbounded(cap: Cap.Key)
    case Refused(cap: Cap.Key, measure: Measure, bound: Units, available: Units)

    def outcome: Outcome = this match
      case Unbounded(_)        => Outcome.Refused
      case Refused(_, _, _, _) => Outcome.Unavailable
      case NotRecovered        => Outcome.Unavailable

  private[models] enum Phase:
    case Ready, Recovering

  final private[models] case class Ledger(
      caps: Map[Cap.Key, Cap],
      history: Vector[Entry],
      reserved: Map[Cap.Key, Units],
      open: Map[Reservation.Id, Reservation],
      next: Reservation.Id,
      included: Set[Cap.Key],
      phase: Phase
  ):
    def ready: Either[Problems, Unit] = phase match
      case Phase.Ready      => Right(())
      case Phase.Recovering => Left(NonEmptyVector.one(Problem.NotRecovered))

    def invalidated: Ledger =
      Ledger(Map.empty, Vector.empty, reserved, open, next, Set.empty, Phase.Recovering)

    def replaced(latest: Vector[Cap], previous: Vector[Entry]): Ledger =
      val settledWhileRecovering = phase match
        case Phase.Recovering => history
        case Phase.Ready      => Vector.empty
      Ledger(
        latest.map(cap => cap.key -> cap).toMap,
        previous ++ settledWhileRecovering,
        reserved,
        open,
        next,
        Set.empty,
        Phase.Ready
      )

    def tally(cap: Cap, now: Spend.At, holding: Map[Cap.Key, Units]): Tally =
      Tally(
        cap = Units.count(cap.limit),
        settled = history.iterator.filter(cap.counts(_, now)).map(entry => Units.count(entry.units)).sum,
        reserved = Units.count(holding.getOrElse(cap.key, Units.none))
      )

    def standing(now: Spend.At): Vector[Standing] =
      caps.values.toVector.sortBy(_.key).map { cap =>
        val counted = tally(cap, now, reserved)
        Standing(
          cap,
          settled = Units.counted(counted.settled),
          reserved = Units.counted(counted.reserved),
          available = Units.counted(Tally.available(counted))
        )
      }

    def frees(key: Cap.Key, bound: Units, now: Spend.At): Option[Spend.At] =
      caps.get(key).flatMap { cap =>
        cap.window.flatMap { window =>
          val counted = history.filter(cap.counts(_, now)).sortBy(_.at)
          val held = Units.count(reserved.getOrElse(key, Units.none))
          val total = counted.iterator.map(entry => Units.count(entry.units)).sum + held
          val limit = Units.count(cap.limit)
          val needed = Units.count(bound).max(BigInt(0))
          @tailrec def released(entries: List[Entry], used: BigInt): Option[Spend.At] = entries match
            case Nil           => None
            case entry :: tail =>
              val remaining = used - Units.count(entry.units)
              if remaining + needed <= limit then Some(window.frees(entry.at))
              else released(tail, remaining)
          if total + needed <= limit then None else released(counted.toList, total)
        }
      }

    def configured(latest: Vector[Cap]): Ledger =
      val kept = caps.filter((key, _) => included.contains(key))
      Ledger(kept ++ latest.map(cap => cap.key -> cap), history, reserved, open, next, included, phase)

    def including(more: Vector[Cap]): Ledger =
      Ledger(caps ++ more.map(cap => cap.key -> cap), history, reserved, open, next, included ++ more.map(_.key), phase)

    def recovered(more: Vector[Cap], previous: Vector[Entry]): Ledger =
      val keys = more.map(_.key).toSet
      val unseen = keys -- included
      Ledger(
        caps ++ more.map(cap => cap.key -> cap),
        history ++ previous.filter(entry => unseen.contains(entry.cap)),
        reserved,
        open,
        next,
        included ++ keys,
        phase
      )

    def excluding(keys: Set[Cap.Key]): Ledger =
      Ledger(
        caps -- keys,
        history.filterNot(entry => keys.contains(entry.cap)),
        reserved,
        open,
        next,
        included -- keys,
        phase
      )

    def reserving(claims: Vector[Claim], now: Spend.At): (Ledger, Either[Problems, Reservation]) =
      val applicable = Claim.merged(claims).filter(claim => caps.contains(claim.cap))
      val refusals = applicable.flatMap { claim =>
        val cap = caps(claim.cap)
        claim.bound match
          case Bound.Unbounded => Vector(Problem.Unbounded(claim.cap))
          case Bound.Of(bound) =>
            val counted = tally(cap, now, reserved)
            Option
              .unless(Tally.admits(counted, Units.count(bound)))(
                Problem.Refused(
                  cap.key,
                  cap.measure,
                  bound = bound,
                  available = Units.counted(Tally.available(counted))
                )
              )
              .toVector
      }
      NonEmptyVector.from(refusals) match
        case Some(problems) => (this, Left(problems))
        case None           =>
          val held = applicable.collect { case Claim(cap, Bound.Of(bound)) => Reservation.Held(cap, bound) }
          val reservation = Reservation(next, held)
          val after = held.foldLeft(reserved) { (sum, claim) =>
            val counted = tally(caps(claim.cap), now, sum)
            sum.updated(claim.cap, Units.counted(Tally.reserving(counted, Units.count(claim.bound)).reserved))
          }
          (
            Ledger(caps, history, after, open.updated(next, reservation), Reservation.Id.next(next), included, phase),
            Right(reservation)
          )

    def settling(reservation: Reservation, actual: Map[Cap.Key, Units], now: Spend.At): (Ledger, Settled) =
      if !open.contains(reservation.id) then (this, Settled.Unknown)
      else
        val spent = reservation.claims.map(held => held -> actual.getOrElse(held.cap, held.bound))
        val after = spent.foldLeft(reserved) { (sum, pair) =>
          val (held, used) = pair
          val kept = Units.count(sum.getOrElse(held.cap, Units.none))
          val settled = Tally.settling(
            Tally(cap = kept, settled = BigInt(0), reserved = kept),
            bound = Units.count(held.bound),
            actual = Units.count(used)
          )
          sum.updated(held.cap, Units.counted(settled.reserved))
        }
        val entries = spent.collect { case (held, used) if Units.count(used) > 0 => Entry(held.cap, now, used) }
        val kept = phase match
          case Phase.Recovering => history ++ entries
          case Phase.Ready => (history ++ entries).filter(entry => caps.get(entry.cap).exists(_.counts(entry, now)))
        val released = spent.iterator.map((held, used) => (Units.count(held.bound) - Units.count(used)).max(0)).sum
        val overran = spent.collect { case (held, used) if Units.count(used) > Units.count(held.bound) => held.cap }
        (
          Ledger(
            caps,
            kept,
            after.filter((_, units) => Units.count(units) > 0),
            open.removed(reservation.id),
            next,
            included,
            phase
          ),
          Settled.Recorded(Units.counted(released), overran)
        )

  private[models] object Ledger:
    def of(caps: Vector[Cap], history: Vector[Entry]): Ledger =
      Ledger(
        caps.map(cap => cap.key -> cap).toMap,
        history,
        Map.empty,
        Map.empty,
        Reservation.Id.first,
        Set.empty,
        Phase.Ready
      )
