package com.histmersion
package domain.catalogue.exchange

import domain.catalogue.events.Event
import domain.catalogue.places.{CatalogueState, Place}
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import util.data.exchange.Bundle
import util.identity.Record

import hearth.kindlings.optics.syntax.*

import java.util.concurrent.atomic.AtomicReference

trait CatalogueAuxiliary:
  def setSiteTypes(values: Vector[CatalogueAuxiliary.SiteType], at: Bundle.Time)(using WriteTx): Either[Problems, Unit]
  def placeAliases(scope: Bundle.Scope)(using ReadTx): Either[Problems, Vector[CatalogueAuxiliary.PlaceAlias]]
  def eventAliases(scope: Bundle.Scope)(using ReadTx): Either[Problems, Vector[CatalogueAuxiliary.EventAlias]]
  def siteTypes(scope: Bundle.Scope)(using ReadTx): Either[Problems, Vector[CatalogueAuxiliary.SiteType]]
  def catalogues(scope: Bundle.Scope)(using ReadTx): Either[Problems, Vector[CatalogueAuxiliary.Catalogue]]
  def corrections(scope: Bundle.Scope)(using ReadTx): Either[Problems, Vector[CatalogueAuxiliary.Corrected]]
  def candidates(scope: Bundle.Scope)(using ReadTx): Either[Problems, Vector[CatalogueAuxiliary.Candidate]]
  def checks(scope: Bundle.Scope)(using ReadTx): Either[Problems, Vector[CatalogueAuxiliary.Check]]

object CatalogueAuxiliary:
  final case class PlaceAlias(value: Place.Alias, placeUid: Id[Record], createdAt: Bundle.Time)
  final case class EventAlias(alias: Event.Id, eventUid: Id[Record], createdAt: Bundle.Time)
  final case class SiteType(placeId: Place.Id, value: Option[Place.Entry.SiteType], checkedAt: Option[Bundle.Time])
  final case class Catalogue(eventUid: Id[Record], record: Event.CatalogueRecord, retrievedAt: Bundle.Time)
  final case class Corrected(value: Event.Correction, eventUid: Option[Id[Record]], updatedAt: Bundle.Time)
  final case class Candidate(eventUid: Id[Record], value: Event.Candidate, computedAt: Bundle.Time)
  final case class Check(eventUid: Id[Record], checkedAt: Bundle.Time)

  final class InMemory(state: AtomicReference[CatalogueState]) extends CatalogueAuxiliary:
    def setSiteTypes(values: Vector[SiteType], at: Bundle.Time)(using WriteTx): Either[Problems, Unit] =
      val _ = CatalogueState.updated(state) { current =>
        val updates =
          values.filter(value => current.places.contains(value.placeId)).map(value => value.placeId -> value).toMap
        current
          .modify(_.places)
          .using(_.map { (id, place) =>
            id -> updates
              .get(id)
              .fold(place)(value =>
                place
                  .modify(_.siteType)
                  .setTo(value.value)
                  .modify(_.siteTypeAsked)
                  .setTo(
                    if value.checkedAt.nonEmpty then Place.Asked.Asked else Place.Asked.Never
                  )
              )
          })
          .modify(_.placeMarks)
          .using(_.map((id, mark) => id -> (if updates.contains(id) then mark.modify(_.updated).setTo(at) else mark)))
          .modify(_.siteTypeTimes)
          .using(times =>
            (times -- updates.keySet) ++ updates.values.flatMap(value => value.checkedAt.map(value.placeId -> _))
          )
      }
      Right(())

    def placeAliases(scope: Bundle.Scope)(using ReadTx): Either[Problems, Vector[PlaceAlias]] =
      val current = state.get()
      Right(
        current.aliases.toVector
          .flatMap { (alias, id) =>
            for
              mark <- current.placeMarks.get(id)
              at <- current.placeAliasTimes.get(alias)
              if current.places.get(id).flatMap(_.dataset).contains(Place.Dataset("local"))
              value <- Bundle.Time.newer(PlaceAlias(Place.Alias(alias, id), mark.uid, at), at, scope.since)
            yield value
          }
          .sortBy(value => Bundle.Cursor.lift.carried(value.value.alias))(using Bundle.Cursor.codepoint)
      )

    def eventAliases(scope: Bundle.Scope)(using ReadTx): Either[Problems, Vector[EventAlias]] =
      val current = state.get()
      Right(
        current.eventAliases.toVector
          .flatMap { (alias, id) =>
            for
              uid <- current.eventUids.get(id)
              at <- current.eventAliasTimes.get(Event.Id.lifted(alias))
              value <- Bundle.Time.newer(EventAlias(Event.Id.lifted(alias), uid, at), at, scope.since)
            yield value
          }
          .sortBy(value => Bundle.Cursor.lift.carried(value.alias))(using Bundle.Cursor.codepoint)
      )

    def siteTypes(scope: Bundle.Scope)(using ReadTx): Either[Problems, Vector[SiteType]] =
      val current = state.get()
      Right(
        current.places.values.toVector
          .filter(value => value.siteType.nonEmpty || current.siteTypeTimes.contains(value.id))
          .flatMap { value =>
            val at = current.siteTypeTimes.get(value.id)
            Option.when(scope.since.isEmpty || at.exists(time => Bundle.Time.newer(value, time, scope.since).nonEmpty))(
              SiteType(value.id, value.siteType, at)
            )
          }
          .sortBy(value => Bundle.Cursor.lift.carried(value.placeId))(using Bundle.Cursor.codepoint)
      )

    def catalogues(scope: Bundle.Scope)(using ReadTx): Either[Problems, Vector[Catalogue]] =
      val current = state.get()
      Right(
        current.catalogueRecords.toVector
          .flatMap { (id: Event.Id, records: Vector[Event.CatalogueRecord]) =>
            records.flatMap { record =>
              for
                uid <- current.eventUids.get(id)
                at <- current.catalogueTimes.get(record.key)
                value <- Bundle.Time.newer(Catalogue(uid, record, at), at, scope.since)
              yield value
            }
          }
          .sortBy(value =>
            (
              value.eventUid.toString,
              Bundle.Cursor.lift.carried(value.record.provider),
              Bundle.Cursor.lift.carried(value.record.providerId)
            )
          )(using Ordering.Tuple3(using Ordering.String, Bundle.Cursor.codepoint, Bundle.Cursor.codepoint))
      )

    def corrections(scope: Bundle.Scope)(using ReadTx): Either[Problems, Vector[Corrected]] =
      val current = state.get()
      Right(
        current.corrections
          .flatMap { correction =>
            current.correctionTimes.get(correction.id).flatMap { at =>
              val uid = Option
                .when(correction.targetKind == Event.Correction.TargetKind.Event)(
                  current.eventUids.get(Event.Id.lift.carried(correction.targetId))
                )
                .flatten
              Bundle.Time.newer(Corrected(correction, uid, at), at, scope.since)
            }
          }
          .sortBy(value =>
            (
              Bundle.Cursor.lift.carried(value.value.targetKind),
              Bundle.Cursor.lift.carried(value.value.targetId),
              Bundle.Cursor.lift.carried(value.value.field.wire)
            )
          )(using Ordering.Tuple3(using Bundle.Cursor.codepoint, Bundle.Cursor.codepoint, Bundle.Cursor.codepoint))
      )

    def candidates(scope: Bundle.Scope)(using ReadTx): Either[Problems, Vector[Candidate]] =
      val current = state.get()
      Right(
        current.candidates.toVector
          .flatMap { (id: Event.Id, candidates: Vector[Event.Candidate]) =>
            candidates.flatMap { candidate =>
              for
                uid <- current.eventUids.get(id)
                at <- current.candidateTimes.get(id -> candidate.citekey)
                if candidate.status != Event.Candidate.Status.Proposed || Bundle.Time
                  .newer(candidate, at, scope.since)
                  .nonEmpty
              yield Candidate(uid, candidate, at)
            }
          }
          .sortBy(value => (value.eventUid.toString, Bundle.Cursor.lift.carried(value.value.citekey)))(using
            Ordering.Tuple2(using Ordering.String, Bundle.Cursor.codepoint)
          )
      )

    def checks(scope: Bundle.Scope)(using ReadTx): Either[Problems, Vector[Check]] =
      val current = state.get()
      Right(
        current.linkChecks.toVector
          .flatMap { id =>
            for
              uid <- current.eventUids.get(id)
              at <- current.eventCheckTimes.get(id)
              value <- Bundle.Time.newer(Check(uid, at), at, scope.since)
            yield value
          }
          .sortBy(_.eventUid.toString)
      )
