package com.histmersion
package domain.catalogue.evidence

import domain.catalogue.places.CatalogueState
import domain.kernel.database.ReadTx
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import util.data.exchange.{Bundle, Carried, Kind}
import util.identity.Record
import util.nonempty.NonEmptyVector

import java.util.concurrent.atomic.AtomicReference

trait AttestationExchange:
  def records(scope: Bundle.Scope, after: Option[Id[Record]], size: Bundle.PageSize)(using
      ReadTx
  ): Either[Problems, Vector[AttestationExchange.Recorded]]

object AttestationExchange:
  final case class Recorded(attestation: Attestation, mark: Carried.Mark, created: Bundle.Time)
  trait Repository extends AttestationExchange

  def apply(repository: Repository): AttestationExchange = new AttestationExchange:
    def records(scope: Bundle.Scope, after: Option[Id[Record]], size: Bundle.PageSize)(using
        ReadTx
    ): Either[Problems, Vector[Recorded]] = repository.records(scope, after, size)

  final class InMemory(state: AtomicReference[CatalogueState]) extends AttestationExchange:
    def records(scope: Bundle.Scope, after: Option[Id[Record]], size: Bundle.PageSize)(using
        ReadTx
    ): Either[Problems, Vector[Recorded]] =
      val current = state.get()
      if current.attestations.exists(value =>
          !current.attestationMarks.contains(value.id) || !current.attestationCreated.contains(value.id)
        )
      then Left(NonEmptyVector.one(Bundle.Refused.InvalidRecord(Kind.Attestation.entry, Bundle.File.Lines(1))))
      else
        val selected = current.attestations
          .flatMap { value =>
            current.attestationMarks
              .get(value.id)
              .filter(mark =>
                after.forall(_.precedes(mark.uid)) && Bundle.Time.newer(mark, mark.updated, scope.since).nonEmpty
              )
              .map(mark => Recorded(value, mark, current.attestationCreated(value.id)))
          }
          .sortWith((a, b) => a.mark.uid.precedes(b.mark.uid))
        Right(Bundle.PageSize.first(size, selected))
