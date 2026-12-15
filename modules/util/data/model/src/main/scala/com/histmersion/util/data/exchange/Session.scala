package com.histmersion
package util.data.exchange

import domain.kernel.database.{ReadTx, Transactor, WriteTx}
import domain.kernel.grant.Granted
import domain.kernel.problem.{Outcome, Problem, Problems}
import util.data.maintenance.Permit
import util.database.SharedState
import util.nonempty.NonEmptyVector

import java.time.Clock

import scala.caps.SharedCapability

final case class Session(bundle: Bundle.Digest, resolutions: Resolution, updatedAt: Option[Bundle.Time])
    derives CanEqual:
  def changed(change: Session.Change, now: Bundle.Time): Either[Problems, Session] =
    if change.expected != updatedAt then Left(NonEmptyVector.one(Session.Refused.Concurrent(bundle)))
    else Right(Session(bundle, change.resolutions, Some(Bundle.Time.advanced(now, updatedAt))))

object Session:
  final case class Change(expected: Option[Bundle.Time], resolutions: Resolution) derives CanEqual

  def empty(bundle: Bundle.Digest): Session = Session(bundle, Resolution.empty, None)

  trait Service extends SharedCapability:
    def get(bundle: Bundle.Digest)(using Granted.SettingsRead): Either[Problems, Session]
    def put(bundle: Bundle.Digest, change: Change)(using Granted.SettingsWrite): Either[Problems, Session]

  trait Repository:
    def find(bundle: Bundle.Digest)(using ReadTx): Either[Problems, Option[Session]]
    def put(session: Session, expected: Option[Bundle.Time])(using WriteTx): Either[Problems, Option[Session]]

  object Service:
    def apply(transactor: Transactor, repository: Repository, clock: Clock, permit: Permit): Service =
      Implementation(transactor, repository, clock, permit)

    final private class Implementation(transactor: Transactor, repository: Repository, clock: Clock, permit: Permit)
        extends Service:
      def get(bundle: Bundle.Digest)(using Granted.SettingsRead): Either[Problems, Session] =
        transactor.read(repository.find(bundle)).map(_.getOrElse(empty(bundle)))

      def put(bundle: Bundle.Digest, change: Change)(using Granted.SettingsWrite): Either[Problems, Session] =
        permit(Permit.Operation.Bundle) {
          transactor.write {
            for
              previous <- repository.find(bundle)
              next <- previous.getOrElse(empty(bundle)).changed(change, Bundle.Time.now(clock))
              saved <- repository.put(next, change.expected)
              result <- saved.toRight(NonEmptyVector.one(Refused.Concurrent(bundle)))
            yield result
          }
        }

    final class InMemory(state: SharedState[Map[Bundle.Digest, Session]], clock: Clock, permit: Permit) extends Service:
      def get(bundle: Bundle.Digest)(using Granted.SettingsRead): Either[Problems, Session] =
        Right(state.get().getOrElse(bundle, empty(bundle)))

      def put(bundle: Bundle.Digest, change: Change)(using Granted.SettingsWrite): Either[Problems, Session] =
        permit(Permit.Operation.Bundle) {
          state.atomically {
            val previous = state.get().getOrElse(bundle, empty(bundle))
            previous.changed(change, Bundle.Time.now(clock)).map { next =>
              state.set(state.get().updated(bundle, next))
              next
            }
          }
        }

  enum Refused extends Problem derives CanEqual:
    case Concurrent(bundle: Bundle.Digest)
    def outcome: Outcome = Outcome.Conflict
