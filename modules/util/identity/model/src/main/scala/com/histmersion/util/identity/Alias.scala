package com.histmersion
package util.identity

import domain.kernel.database.{ReadTx, Transactor}
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import kernel.Newtype
import util.database.SharedState

import io.github.iltotore.iron.constraint.any.Pure

import scala.caps.SharedCapability

final case class Alias(
    retired: Id[Record],
    current: Id[Record],
    kind: Record.Kind,
    merge: Option[Id[Alias.Merge]],
    created: Record.Time
) derives CanEqual

object Alias:
  sealed trait Merge

  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    private[Alias] def added(one: Count, other: Count): Count = carry(unwrap(one) + unwrap(other))

  trait History extends SharedCapability:
    def redirects(record: Id[Record]): Either[Problems, Vector[Alias]]
    def counts(merges: Set[Id[Merge]]): Either[Problems, Map[Id[Merge], Count]]

  object History:
    trait Repository:
      def redirects(record: Id[Record])(using ReadTx): Either[Problems, Vector[Alias]]
      def counts(merges: Set[Id[Merge]])(using ReadTx): Either[Problems, Map[Id[Merge], Count]]

    def apply(transactor: Transactor, repository: Repository): History = Implementation(transactor, repository)

    final private class Implementation(transactor: Transactor, repository: Repository) extends History:
      def redirects(record: Id[Record]): Either[Problems, Vector[Alias]] = transactor.read(repository.redirects(record))
      def counts(merges: Set[Id[Merge]]): Either[Problems, Map[Id[Merge], Count]] =
        if merges.isEmpty then Right(Map.empty) else transactor.read(repository.counts(merges))

    final class InMemory(state: SharedState[IdentityExchange.State]) extends History:
      def redirects(record: Id[Record]): Either[Problems, Vector[Alias]] = state.readOnly {
        Right(
          state
            .get()
            .redirects
            .filter(value => value.retired == record || value.current == record)
            .sortWith((left, right) => left.retired.precedes(right.retired))
        )
      }
      def counts(merges: Set[Id[Merge]]): Either[Problems, Map[Id[Merge], Count]] = state.readOnly {
        Right(
          state
            .get()
            .redirects
            .flatMap(_.merge.filter(merges))
            .groupMapReduce(identity)(_ => Count(1))((one, other) => Count.added(one = one, other = other))
        )
      }

  type Name = Name.T
  object Name extends Newtype[String, Pure]:
    def listed: Ordering[Name] = Ordering.fromLessThan((left, right) =>
      val a = unwrap(left).codePoints().iterator()
      val b = unwrap(right).codePoints().iterator()
      var result = 0
      while result == 0 && a.hasNext && b.hasNext do result = Integer.compare(a.nextInt(), b.nextInt())
      if result != 0 then result < 0 else !a.hasNext && b.hasNext
    )

  final case class Removed(name: Name, record: Id[Record], origin: Id[Origin], deleted: Record.Time) derives CanEqual
