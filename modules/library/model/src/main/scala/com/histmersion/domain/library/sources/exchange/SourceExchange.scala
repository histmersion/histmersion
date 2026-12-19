package com.histmersion
package domain.library.sources.exchange

import domain.kernel.database.ReadTx
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import domain.library.{Citekey, LibraryState}
import domain.library.citations.Edge
import domain.library.findings.Finding
import domain.library.sources.{Body, Source}
import kernel.Newtype
import util.data.exchange.Bundle
import util.database.SharedState
import util.identity.Record
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure

import java.nio.charset.StandardCharsets.UTF_8
import java.security.MessageDigest

import scala.annotation.tailrec

trait SourceExchange:
  def source(uid: Id[Record])(using ReadTx): Either[Problems, Option[Source]]
  def aliases(scope: Bundle.Scope, after: Option[Citekey], size: Bundle.PageSize)(using
      ReadTx
  ): Either[Problems, Vector[SourceExchange.Alias]]
  def sources(scope: Bundle.Scope, after: Option[Id[Record]], size: Bundle.PageSize)(using
      ReadTx
  ): Either[Problems, Vector[Source]]
  def known(keys: Set[Citekey])(using ReadTx): Either[Problems, Map[Citekey, Source]]
  def scan(citekey: Citekey)(using ReadTx): Either[Problems, Option[Body.Text]]
  def scans(citekeys: Set[Citekey])(using ReadTx): Either[Problems, Map[Citekey, Body.Text]]
  def scanned(using ReadTx): Either[Problems, Map[Citekey, Bundle.Digest]]
  def isbns(uid: Id[Record])(using ReadTx): Either[Problems, Vector[Source.Isbn]]

object SourceExchange:
  def digestOf(body: Body.Text): Bundle.Digest = Hex.digest(body)

  private object Hex extends Newtype[String, Pure]:
    private[SourceExchange] def digest(body: Body.Text): Bundle.Digest =
      val bytes = MessageDigest.getInstance("SHA-256").digest(unwrap(lift.carried(body)).getBytes(UTF_8))
      Bundle.Digest.lift
        .parsed(carry(bytes.iterator.map(byte => f"${byte & 255}%02x").mkString))
        .fold(refusal => throw IllegalStateException(refusal.toString), identity)

  enum Import:
    case Stored(source: Source, expected: Option[Source.Time], isbns: Vector[Source.Isbn])
    case Scanned(citekey: Citekey, scan: Option[Body.Text], body: Body)
    case Rewired(citekey: Citekey, wired: Edge.Wired, at: Source.Time)
    case Aliased(alias: Alias)
    case Found(finding: Finding)
    case RemovedSource(citekey: Citekey)
    case RemovedFinding(uid: Id[Record])

  final case class Alias(value: Source.Alias, uid: Id[Record], created: Source.Time)

  trait Repository:
    def source(uid: Id[Record])(using ReadTx): Either[Problems, Option[Source]]
    def aliases(scope: Bundle.Scope, after: Option[Citekey], size: Bundle.PageSize)(using
        ReadTx
    ): Either[Problems, Vector[Alias]]
    def sources(scope: Bundle.Scope, after: Option[Id[Record]], size: Bundle.PageSize)(using
        ReadTx
    ): Either[Problems, Vector[Source]]
    def known(keys: Set[Citekey])(using ReadTx): Either[Problems, Map[Citekey, Source]]
    def scan(citekey: Citekey)(using ReadTx): Either[Problems, Option[Body.Text]]
    def scans(citekeys: Set[Citekey])(using ReadTx): Either[Problems, Map[Citekey, Body.Text]]
    def scanned(using ReadTx): Either[Problems, Map[Citekey, Bundle.Digest]]
    def isbns(uid: Id[Record])(using ReadTx): Either[Problems, Vector[Source.Isbn]]

  def apply(repository: Repository): SourceExchange = Implementation(repository)

  final private class Implementation(repository: Repository) extends SourceExchange:
    def source(uid: Id[Record])(using ReadTx): Either[Problems, Option[Source]] = repository.source(uid)
    def aliases(scope: Bundle.Scope, after: Option[Citekey], size: Bundle.PageSize)(using
        ReadTx
    ): Either[Problems, Vector[Alias]] = repository.aliases(scope, after, size)
    def sources(scope: Bundle.Scope, after: Option[Id[Record]], size: Bundle.PageSize)(using
        ReadTx
    ): Either[Problems, Vector[Source]] = repository.sources(scope, after, size)
    def known(keys: Set[Citekey])(using ReadTx): Either[Problems, Map[Citekey, Source]] = repository.known(keys)
    def scan(citekey: Citekey)(using ReadTx): Either[Problems, Option[Body.Text]] = repository.scan(citekey)
    def scans(citekeys: Set[Citekey])(using ReadTx): Either[Problems, Map[Citekey, Body.Text]] =
      repository.scans(citekeys)
    def scanned(using ReadTx): Either[Problems, Map[Citekey, Bundle.Digest]] = repository.scanned
    def isbns(uid: Id[Record])(using ReadTx): Either[Problems, Vector[Source.Isbn]] = repository.isbns(uid)

  final class InMemory(state: SharedState[LibraryState]) extends SourceExchange:
    def source(uid: Id[Record])(using ReadTx): Either[Problems, Option[Source]] = Right(
      state.get().sources.values.find(_.uid == uid)
    )
    def aliases(scope: Bundle.Scope, after: Option[Citekey], size: Bundle.PageSize)(using
        ReadTx
    ): Either[Problems, Vector[Alias]] =
      val current = state.get()
      val selected =
        current.renamed.toVector.filter((key, _) => after.forall(summon[Ordering[Citekey]].lt(_, key))).sortBy(_._1)
      @tailrec def loop(rest: List[(Citekey, Citekey)], found: Vector[Alias]): Either[Problems, Vector[Alias]] =
        rest match
          case Nil                   => Right(Bundle.PageSize.first(size, found))
          case (former, key) :: tail =>
            val row = for
              source <- current.sources.get(key).toRight(NonEmptyVector.one(Source.Problem.Missing(key)))
              at <- current.aliasTimes.get(former).toRight(NonEmptyVector.one(Bundle.Refused.ConcurrentSnapshot))
            yield Bundle.Time.newer(
              Alias(Source.Alias(former = former, current = key), source.uid, at),
              Bundle.Time.lift.carried(at),
              scope.since
            )
            row match
              case Left(problems) => Left(problems)
              case Right(value)   => loop(tail, found ++ value)
      loop(selected.toList, Vector.empty)
    def sources(scope: Bundle.Scope, after: Option[Id[Record]], size: Bundle.PageSize)(using
        ReadTx
    ): Either[Problems, Vector[Source]] = Right(
      Bundle.PageSize.first(
        size,
        state
          .get()
          .sources
          .values
          .toVector
          .filter(source =>
            after.forall(_.precedes(source.uid)) &&
              Bundle.Time.newer(source, Bundle.Time.lift.carried(source.updated), scope.since).nonEmpty
          )
          .sortWith((left, right) => left.uid.precedes(right.uid))
      )
    )
    def known(keys: Set[Citekey])(using ReadTx): Either[Problems, Map[Citekey, Source]] =
      Right(state.get().sources.filter((key, _) => keys.contains(key)))
    def scan(citekey: Citekey)(using ReadTx): Either[Problems, Option[Body.Text]] = Right(
      state.get().scans.get(citekey)
    )
    def scans(citekeys: Set[Citekey])(using ReadTx): Either[Problems, Map[Citekey, Body.Text]] = Right(
      state.get().scans.filter((key, _) => citekeys.contains(key))
    )
    def scanned(using ReadTx): Either[Problems, Map[Citekey, Bundle.Digest]] = Right(
      state.get().scans.map((key, body) => key -> SourceExchange.digestOf(body))
    )
    def isbns(uid: Id[Record])(using ReadTx): Either[Problems, Vector[Source.Isbn]] =
      Right(state.get().isbns.getOrElse(uid, Vector.empty).sorted(using Source.Isbn.codepoint))
