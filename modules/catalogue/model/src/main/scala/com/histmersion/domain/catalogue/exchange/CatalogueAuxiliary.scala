package com.histmersion
package domain.catalogue.exchange

import domain.catalogue.events.Event
import domain.catalogue.places.{CatalogueState, Place}
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import util.data.exchange.Bundle
import util.database.SharedState
import util.identity.Record

import hearth.kindlings.optics.syntax.*

import scala.math.Ordering.Implicits.infixOrderingOps

trait CatalogueAuxiliary:
  def imported(value: CatalogueAuxiliary.Import)(using WriteTx): Either[Problems, Unit]
  def setSiteTypes(values: Vector[CatalogueAuxiliary.SiteType], at: Bundle.Time)(using WriteTx): Either[Problems, Unit]
  def placeAliases(scope: Bundle.Scope)(using ReadTx): Either[Problems, Vector[CatalogueAuxiliary.PlaceAlias]]
  def eventAliases(scope: Bundle.Scope)(using ReadTx): Either[Problems, Vector[CatalogueAuxiliary.EventAlias]]
  def siteTypes(scope: Bundle.Scope)(using ReadTx): Either[Problems, Vector[CatalogueAuxiliary.SiteType]]
  def catalogues(scope: Bundle.Scope)(using ReadTx): Either[Problems, Vector[CatalogueAuxiliary.Catalogue]]
  def corrections(scope: Bundle.Scope)(using ReadTx): Either[Problems, Vector[CatalogueAuxiliary.Corrected]]
  def candidates(scope: Bundle.Scope)(using ReadTx): Either[Problems, Vector[CatalogueAuxiliary.Candidate]]
  def checks(scope: Bundle.Scope)(using ReadTx): Either[Problems, Vector[CatalogueAuxiliary.Check]]

object CatalogueAuxiliary:
  final case class Import(
      placeAliases: Vector[PlaceAlias] = Vector.empty,
      eventAliases: Vector[EventAlias] = Vector.empty,
      siteTypes: Vector[SiteType] = Vector.empty,
      catalogues: Vector[Catalogue] = Vector.empty,
      corrections: Vector[Corrected] = Vector.empty,
      candidates: Vector[Candidate] = Vector.empty,
      checks: Vector[Check] = Vector.empty
  )
  final case class PlaceAlias(value: Place.Alias, placeUid: Id[Record], createdAt: Bundle.Time)
  final case class EventAlias(alias: Event.Id, eventUid: Id[Record], createdAt: Bundle.Time)
  final case class SiteType(placeId: Place.Id, value: Option[Place.Entry.SiteType], checkedAt: Option[Bundle.Time])
  final case class Catalogue(eventUid: Id[Record], record: Event.CatalogueRecord, retrievedAt: Bundle.Time)
  final case class Corrected(value: Event.Correction, eventUid: Option[Id[Record]], updatedAt: Bundle.Time)
  final case class Candidate(eventUid: Id[Record], value: Event.Candidate, computedAt: Bundle.Time)
  final case class Check(eventUid: Id[Record], checkedAt: Bundle.Time)

  final class InMemory(state: SharedState[CatalogueState]) extends CatalogueAuxiliary:
    def imported(value: Import)(using WriteTx): Either[Problems, Unit] = state.joined {
      val _ = CatalogueState.updated(state) { current =>
        val places = current.placeMarks.map((id, mark) => mark.uid -> id)
        val events = current.eventUids.map(_.swap)
        val aliases = value.placeAliases.filter(alias =>
          places.contains(alias.placeUid) &&
            !current.places.contains(Place.Id.lift.carried(alias.value.alias)) &&
            !current.aliases.contains(alias.value.alias)
        )
        val eventAliases = value.eventAliases.filter(alias =>
          events.contains(alias.eventUid) && !current.events.contains(alias.alias) &&
            !current.eventAliases.contains(Event.Id.rawOf(alias.alias))
        )
        val siteTypes = value.siteTypes.filter(value =>
          current.places.contains(value.placeId) && value.checkedAt.exists(at =>
            current.siteTypeTimes.get(value.placeId).forall(_ < at)
          )
        )
        val catalogues = value.catalogues.filter(value =>
          events.contains(value.eventUid) && current.catalogueTimes.get(value.record.key).forall(_ < value.retrievedAt)
        )
        val checks = value.checks.filter(value =>
          events
            .contains(value.eventUid) && current.eventCheckTimes.get(events(value.eventUid)).forall(_ < value.checkedAt)
        )
        val corrected = value.corrections.filter(value =>
          current.corrections
            .find(old =>
              old.targetKind == value.value.targetKind &&
                old.targetId == value.value.targetId && old.field == value.value.field
            )
            .flatMap(old => current.correctionTimes.get(old.id))
            .forall(_ < value.updatedAt)
        )
        val corrections = corrected.zipWithIndex.map { (value, index) =>
          val id = current.corrections
            .find(old =>
              old.targetKind == value.value.targetKind &&
                old.targetId == value.value.targetId && old.field == value.value.field
            )
            .map(_.id)
            .getOrElse(
              Event.Correction.Id.lifted(CatalogueState.LastCorrectionId.rawOf(current.lastCorrectionId) + index + 1L)
            )
          value.modify(_.value).setTo(value.value.modify(_.id).setTo(id))
        }
        current
          .modify(_.aliases)
          .using(_ ++ aliases.map(alias => alias.value.alias -> places(alias.placeUid)))
          .modify(_.placeAliasTimes)
          .using(_ ++ aliases.map(alias => alias.value.alias -> alias.createdAt))
          .modify(_.eventAliases)
          .using(_ ++ eventAliases.map(alias => Event.Id.rawOf(alias.alias) -> events(alias.eventUid)))
          .modify(_.eventAliasTimes)
          .using(_ ++ eventAliases.map(alias => alias.alias -> alias.createdAt))
          .modify(_.places)
          .using(kept =>
            siteTypes.foldLeft(kept) { (done, value) =>
              done.updated(
                value.placeId,
                done(value.placeId)
                  .modify(_.siteType)
                  .setTo(value.value)
                  .modify(_.siteTypeAsked)
                  .setTo(Place.Asked.Asked)
              )
            }
          )
          .modify(_.siteTypeTimes)
          .using(_ ++ siteTypes.flatMap(value => value.checkedAt.map(value.placeId -> _)))
          .modify(_.catalogueRecords)
          .using(kept =>
            catalogues.foldLeft(kept) { (done, value) =>
              val id = events(value.eventUid)
              done.updated(id, done.getOrElse(id, Vector.empty).filterNot(_.key == value.record.key) :+ value.record)
            }
          )
          .modify(_.catalogueTimes)
          .using(_ ++ catalogues.map(value => value.record.key -> value.retrievedAt))
          .modify(_.corrections)
          .using(kept => kept.filterNot(old => corrections.exists(_.value.id == old.id)) ++ corrections.map(_.value))
          .modify(_.correctionTimes)
          .using(_ ++ corrections.map(value => value.value.id -> value.updatedAt))
          .modify(_.lastCorrectionId)
          .setTo(
            CatalogueState.LastCorrectionId.counted(
              CatalogueState.LastCorrectionId.rawOf(current.lastCorrectionId) + corrections.size
            )
          )
          .modify(_.candidates)
          .using(kept =>
            value.candidates.filter(value => events.contains(value.eventUid)).foldLeft(kept) { (done, value) =>
              val id = events(value.eventUid)
              val rows = done.getOrElse(id, Vector.empty)
              val previous = rows.find(_.citekey == value.value.citekey)
              val status = previous.fold(value.value.status)(old =>
                if old.status == Event.Candidate.Status.Confirmed || value.value.status == Event.Candidate.Status.Confirmed
                then Event.Candidate.Status.Confirmed
                else if old.status == Event.Candidate.Status.Rejected || value.value.status == Event.Candidate.Status.Rejected
                then Event.Candidate.Status.Rejected
                else Event.Candidate.Status.Proposed
              )
              val latest =
                if current.candidateTimes.get(id -> value.value.citekey).forall(_ < value.computedAt) then value.value
                else previous.getOrElse(value.value)
              done.updated(
                id,
                rows.filterNot(_.citekey == value.value.citekey) :+ latest
                  .modify(_.eventId)
                  .setTo(id)
                  .modify(_.status)
                  .setTo(status)
              )
            }
          )
          .modify(_.candidateTimes)
          .using(kept =>
            value.candidates.filter(value => events.contains(value.eventUid)).foldLeft(kept) { (done, value) =>
              val key = events(value.eventUid) -> value.value.citekey
              done.updated(key, done.get(key).fold(value.computedAt)(_.max(value.computedAt)))
            }
          )
          .modify(_.linkChecks)
          .using(_ ++ checks.map(value => events(value.eventUid)))
          .modify(_.eventCheckTimes)
          .using(_ ++ checks.map(value => events(value.eventUid) -> value.checkedAt))
      }
      Right(())
    }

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
