package com.histmersion
package domain.catalogue.places

import domain.catalogue.events.{Event, EventImportService}
import domain.catalogue.evidence.Attestation
import domain.catalogue.gazetteer.GazetteerService
import domain.catalogue.maptiles.MapTileService
import domain.kernel.creator.Creator
import domain.kernel.entity.Id as EntityId
import domain.kernel.problem.Problems
import kernel.Newtype
import util.data.exchange.{Bundle, Carried}
import util.database.SharedState
import util.identity.Record

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import scala.annotation.tailrec

final case class CatalogueState(
    places: Map[Place.Id, Place] = Map.empty,
    placeMarks: Map[Place.Id, Carried.Mark] = Map.empty,
    placePeriods: Map[Place.Id, Option[Place.Period]] = Map.empty,
    placeAliasTimes: Map[Place.Alias.Alias, Bundle.Time] = Map.empty,
    siteTypeTimes: Map[Place.Id, Bundle.Time] = Map.empty,
    names: Vector[Place.Name] = Vector.empty,
    relations: Vector[Place.Relation] = Vector.empty,
    scopeRelations: Vector[Place.ScopeRelation] = Vector.empty,
    renamed: Map[Place.Id, Place.Id] = Map.empty,
    footprints: Vector[Place.Footprint] = Vector.empty,
    links: Vector[Place.Link] = Vector.empty,
    overrides: Vector[Place.Override] = Vector.empty,
    overrideCreators: Map[Place.Id, Creator] = Map.empty,
    overrideCreated: Map[Place.Id, Bundle.Time] = Map.empty,
    overrideTimes: Map[Place.Id, Bundle.Time] = Map.empty,
    aliases: Map[Place.Alias.Alias, Place.Id] = Map.empty,
    removals: Set[Place.Id] = Set.empty,
    removalLabels: Map[Place.Id, Place.Label] = Map.empty,
    removalReasons: Map[Place.Id, Place.Override.Reason] = Map.empty,
    removalTimes: Map[Place.Id, Bundle.Time] = Map.empty,
    placements: Set[(String, Place.Id)] = Set.empty,
    findings: Vector[FindingPlaces.Finding] = Vector.empty,
    types: Vector[Place.Type] = Vector.empty,
    descriptions: Vector[Place.Description] = Vector.empty,
    counts: Map[Place.Id, Place.Entry.Counts] = Map.empty,
    seenRefs: Map[String, Set[String]] = Map.empty,
    seedVersions: Map[String, Int] = Map.empty,
    gazetteerSources: Vector[GazetteerService.StoredSource] = Vector.empty,
    mediaSites: Set[Place.Id] = Set.empty,
    events: Map[Event.Id, Event] = Map.empty,
    eventUids: Map[Event.Id, EntityId[Record]] = Map.empty,
    eventMarks: Map[Event.Id, Carried.Mark] = Map.empty,
    eventAliasTimes: Map[Event.Id, Bundle.Time] = Map.empty,
    catalogueTimes: Map[Event.CatalogueRecord.Key, Bundle.Time] = Map.empty,
    correctionTimes: Map[Event.Correction.Id, Bundle.Time] = Map.empty,
    candidateTimes: Map[(Event.Id, Event.Citekey), Bundle.Time] = Map.empty,
    eventCheckTimes: Map[Event.Id, Bundle.Time] = Map.empty,
    eventDatings: Vector[Event.Dating] = Vector.empty,
    eventEdges: Vector[Event.Edge] = Vector.empty,
    eventParticipants: Vector[Event.Participant] = Vector.empty,
    eventAliases: Map[String, Event.Id] = Map.empty,
    canonicalSources: Map[String, Event.Citekey] = Map.empty,
    attestations: Vector[Attestation] = Vector.empty,
    attestationMarks: Map[Attestation.Id, Carried.Mark] = Map.empty,
    attestationCreated: Map[Attestation.Id, Bundle.Time] = Map.empty,
    lastAttestationId: CatalogueState.LastAttestationId = CatalogueState.LastAttestationId.counted(0),
    linkChecks: Set[Event.Id] = Set.empty,
    corrections: Vector[Event.Correction] = Vector.empty,
    catalogueRefs: Map[Event.Id, Vector[Event.CatalogueRef]] = Map.empty,
    eventFindings: Vector[Event.FindingRef.Located] = Vector.empty,
    clippedPlaceGeometry: Map[Place.Id, Place.Geometry] = Map.empty,
    candidates: Map[Event.Id, Vector[Event.Candidate]] = Map.empty,
    catalogueRecords: Map[Event.Id, Vector[Event.CatalogueRecord]] = Map.empty,
    importParts: Map[Event.Catalogue, Map[EventImportService.Part, EventImportService.Count]] = Map.empty,
    lastCorrectionId: CatalogueState.LastCorrectionId = CatalogueState.LastCorrectionId.counted(0),
    mapVersions: Map[MapTileService.Group, MapTileService.Version] = Map.empty
)

object CatalogueState:
  private[catalogue] def updated(state: SharedState[CatalogueState])(
      step: CatalogueState -> CatalogueState
  ): CatalogueState =
    state.updateAndGet { before =>
      val after = step(before)
      after.modify(_.mapVersions).setTo(MapTileService.versionsAfter(before = before, after = after))
    }

  private[catalogue] def compareAndSet(state: SharedState[CatalogueState])(
      before: CatalogueState,
      after: CatalogueState
  ): Boolean =
    val generations = MapTileService.versionsAfter(before = before, after = after)
    state.compareAndSet(before = before, after = after.modify(_.mapVersions).setTo(generations))

  private[catalogue] def changed[A](state: SharedState[CatalogueState])(
      step: CatalogueState => Either[Problems, (CatalogueState, A)]
  ): Either[Problems, A] =
    @tailrec
    def attempt(): Either[Problems, A] =
      val kept = state.get()
      step(kept) match
        case Left(problems)           => Left(problems)
        case Right((written, answer)) =>
          val changed = MapTileService.versionsAfter(before = kept, after = written)
          if state.compareAndSet(before = kept, after = written.modify(_.mapVersions).setTo(changed)) then Right(answer)
          else attempt()
    attempt()

  type LastCorrectionId = LastCorrectionId.T
  object LastCorrectionId extends Newtype[Long, Pure]:
    private[catalogue] def counted(raw: Long): LastCorrectionId = carry(raw)
    private[catalogue] def rawOf(value: LastCorrectionId): Long = unwrap(value)

  type LastAttestationId = LastAttestationId.T
  object LastAttestationId extends Newtype[Long, Pure]:
    private[catalogue] def counted(raw: Long): LastAttestationId = carry(raw)
    private[catalogue] def rawOf(value: LastAttestationId): Long = unwrap(value)

  def empty: CatalogueState = CatalogueState(
    places = Map.empty,
    names = Vector.empty,
    relations = Vector.empty,
    scopeRelations = Vector.empty,
    renamed = Map.empty,
    footprints = Vector.empty,
    links = Vector.empty,
    overrides = Vector.empty,
    aliases = Map.empty,
    removals = Set.empty,
    placements = Set.empty,
    types = Vector.empty,
    descriptions = Vector.empty,
    counts = Map.empty,
    seenRefs = Map.empty,
    seedVersions = Map.empty,
    gazetteerSources = Vector.empty,
    events = Map.empty,
    eventDatings = Vector.empty,
    eventEdges = Vector.empty,
    eventParticipants = Vector.empty,
    eventAliases = Map.empty,
    canonicalSources = Map.empty,
    attestations = Vector.empty,
    lastAttestationId = CatalogueState.LastAttestationId.counted(0),
    linkChecks = Set.empty,
    corrections = Vector.empty,
    catalogueRefs = Map.empty,
    candidates = Map.empty
  )
