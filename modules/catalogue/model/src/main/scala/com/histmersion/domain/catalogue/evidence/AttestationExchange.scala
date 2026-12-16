package com.histmersion
package domain.catalogue.evidence

import domain.catalogue.places.CatalogueState
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import util.data.exchange.{Bundle, Carried, Kind}
import util.database.SharedState
import util.identity.Record
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*

trait AttestationExchange:
  def imported(values: Vector[AttestationExchange.Recorded])(using WriteTx): Either[Problems, Unit]
  def records(scope: Bundle.Scope, after: Option[Id[Record]], size: Bundle.PageSize)(using
      ReadTx
  ): Either[Problems, Vector[AttestationExchange.Recorded]]

object AttestationExchange:
  final case class Recorded(attestation: Attestation, mark: Carried.Mark, created: Bundle.Time)
  trait Repository extends AttestationExchange

  def apply(repository: Repository): AttestationExchange = new AttestationExchange:
    def imported(values: Vector[Recorded])(using WriteTx): Either[Problems, Unit] = repository.imported(values)
    def records(scope: Bundle.Scope, after: Option[Id[Record]], size: Bundle.PageSize)(using
        ReadTx
    ): Either[Problems, Vector[Recorded]] = repository.records(scope, after, size)

  final class InMemory(state: SharedState[CatalogueState]) extends AttestationExchange:
    def imported(values: Vector[Recorded])(using WriteTx): Either[Problems, Unit] = state.joined {
      values.foreach { value =>
        val _ = CatalogueState.updated(state) { current =>
          val previous = current.attestationMarks.find(_._2.uid == value.mark.uid)
          val next = CatalogueState.LastAttestationId.rawOf(current.lastAttestationId) + 1L
          val id = previous.fold(Attestation.Id.lifted(next))(_._1)
          val mark = previous.fold(value.mark)(old => value.mark.modify(_.creator).setTo(old._2.creator))
          current
            .modify(_.attestations)
            .using(_.filterNot(_.id == id) :+ value.attestation.modify(_.id).setTo(id))
            .modify(_.attestationMarks)
            .using(_.updated(id, mark))
            .modify(_.attestationCreated)
            .using(_.updated(id, value.created))
            .modify(_.lastAttestationId)
            .setTo(
              if previous.isEmpty then CatalogueState.LastAttestationId.counted(next) else current.lastAttestationId
            )
        }
      }
      Right(())
    }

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
