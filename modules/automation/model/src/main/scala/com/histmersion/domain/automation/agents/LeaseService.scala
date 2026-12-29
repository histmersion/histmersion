package com.histmersion
package domain.automation.agents

import domain.kernel.database.{ReadTx, Transactor, WriteTx}
import domain.kernel.problem.{Outcome, Problem, Problems}
import util.database.{SharedState, SharedTransactor}
import util.nonempty.NonEmptyVector

import java.time.Clock

trait LeaseService:
  def claim(name: Lease.Name, owner: Lease.Owner, ttl: Lease.Ttl): Either[Problems, Lease.Standing]
  def takeOver(name: Lease.Name, owner: Lease.Owner, ttl: Lease.Ttl): Either[Problems, Lease]
  def holder(name: Lease.Name): Either[Problems, Option[Lease]]
  def release(lease: Lease): Either[Problems, Boolean]
  def fenced[A](lease: Lease)(publish: => Either[Problems, A]): Either[Problems, A]

object LeaseService:
  trait Repository:
    def locked(name: Lease.Name)(using WriteTx): Either[Problems, Option[Lease]]
    def renewable(name: Lease.Name)(using WriteTx): Either[Problems, Option[Lease]]
    def renewed(lease: Lease)(using WriteTx): Either[Problems, Lease]
    def shared(name: Lease.Name)(using WriteTx): Either[Problems, Option[Lease]]
    def holder(name: Lease.Name)(using ReadTx): Either[Problems, Option[Lease]]
    def stored(lease: Lease)(using WriteTx): Either[Problems, Lease]

  enum Refused extends Problem derives CanEqual:
    case Fenced(lease: Lease)

    def outcome: Outcome = Outcome.Conflict

  private def fencedOff[A](lease: Lease): Either[Problems, A] = Left(NonEmptyVector.one(Refused.Fenced(lease)))

  def apply(transactor: Transactor, shared: SharedTransactor, repository: Repository, clock: Clock): LeaseService =
    Implementation(transactor, shared, repository, clock)

  final private class Implementation(
      transactor: Transactor,
      shared: SharedTransactor,
      repository: Repository,
      clock: Clock
  ) extends LeaseService:
    def claim(name: Lease.Name, owner: Lease.Owner, ttl: Lease.Ttl): Either[Problems, Lease.Standing] =
      transactor.write(
        repository.renewable(name).flatMap { current =>
          Lease.claimed(current, name, owner, clock.instant(), ttl) match
            case Lease.Standing.Renewed(lease)    => repository.renewed(lease).map(Lease.Standing.Renewed(_))
            case Lease.Standing.Elsewhere(holder) => Right(Lease.Standing.Elsewhere(holder))
            case Lease.Standing.Taken(_)          =>
              repository.locked(name).flatMap { latest =>
                Lease.claimed(latest, name, owner, clock.instant(), ttl) match
                  case Lease.Standing.Renewed(lease)    => repository.stored(lease).map(Lease.Standing.Renewed(_))
                  case Lease.Standing.Taken(lease)      => repository.stored(lease).map(Lease.Standing.Taken(_))
                  case Lease.Standing.Elsewhere(holder) => Right(Lease.Standing.Elsewhere(holder))
              }
        }
      )

    def takeOver(name: Lease.Name, owner: Lease.Owner, ttl: Lease.Ttl): Either[Problems, Lease] =
      transactor.write(repository.locked(name).flatMap(current => repository.stored(taken(current, name, owner, ttl))))

    def holder(name: Lease.Name): Either[Problems, Option[Lease]] = transactor.read(repository.holder(name))

    def release(lease: Lease): Either[Problems, Boolean] =
      transactor.write(
        repository
          .locked(lease.name)
          .flatMap(
            _.flatMap(current => Lease.released(current = current, lease = lease, now = clock.instant()))
              .fold(Right(false))(repository.stored(_).map(_ => true))
          )
      )

    def fenced[A](lease: Lease)(publish: => Either[Problems, A]): Either[Problems, A] =
      shared.atomically(
        transactor
          .write(repository.shared(lease.name))
          .flatMap(current => if Lease.acts(current, lease, clock.instant()) then publish else fencedOff(lease))
      )

    private def taken(current: Option[Lease], name: Lease.Name, owner: Lease.Owner, ttl: Lease.Ttl): Lease =
      LeaseService.takenOver(current, name, owner, ttl, clock)

  final class InMemory(state: SharedState[Map[Lease.Name, Lease]], clock: Clock) extends LeaseService:
    def claim(name: Lease.Name, owner: Lease.Owner, ttl: Lease.Ttl): Either[Problems, Lease.Standing] =
      state.atomically {
        val standing = Lease.claimed(state.get().get(name), name, owner, clock.instant(), ttl)
        standing match
          case Lease.Standing.Renewed(lease) => kept(lease)
          case Lease.Standing.Taken(lease)   => kept(lease)
          case Lease.Standing.Elsewhere(_)   => ()
        Right(standing)
      }

    def takeOver(name: Lease.Name, owner: Lease.Owner, ttl: Lease.Ttl): Either[Problems, Lease] =
      state.atomically {
        val lease = LeaseService.takenOver(state.get().get(name), name, owner, ttl, clock)
        kept(lease)
        Right(lease)
      }

    def holder(name: Lease.Name): Either[Problems, Option[Lease]] = Right(state.get().get(name))

    def release(lease: Lease): Either[Problems, Boolean] =
      state.atomically {
        val released = state
          .get()
          .get(lease.name)
          .flatMap(current => Lease.released(current = current, lease = lease, now = clock.instant()))
        released.foreach(kept)
        Right(released.isDefined)
      }

    def fenced[A](lease: Lease)(publish: => Either[Problems, A]): Either[Problems, A] =
      state.atomically(
        if Lease.acts(state.get().get(lease.name), lease, clock.instant()) then publish else fencedOff(lease)
      )

    private def kept(lease: Lease): Unit =
      val _ = state.updateAndGet(_.updated(lease.name, lease))

  private def takenOver(
      current: Option[Lease],
      name: Lease.Name,
      owner: Lease.Owner,
      ttl: Lease.Ttl,
      clock: Clock
  ): Lease =
    val now = clock.instant()
    val fence = current.fold(Lease.Fence.none)(_.fence)
    Lease(
      name,
      owner,
      Lease.Fence.of(Lease.Fence.counted(fence) + 1),
      Lease.Until.at(now.plus(Lease.Ttl.seconds(ttl)))
    )
