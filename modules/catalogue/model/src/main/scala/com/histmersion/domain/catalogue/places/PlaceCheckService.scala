package com.histmersion
package domain.catalogue.places

import domain.catalogue.events.Event
import domain.catalogue.evidence.Attestation
import domain.catalogue.gazetteer.{Gazetteer, GazetteerService, Geocode}
import domain.kernel.database.{ReadTx, Transactor, WriteTx}
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import kernel.Newtype
import util.database.SharedState

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import java.time.{Clock, Duration}
import java.util.Locale

import scala.annotation.tailrec

trait PlaceCheckService:
  def proposals()(using Granted.CatalogueRead): Either[Problems, Vector[PlaceReview.Proposal]]
  def reclassify()(using Granted.CatalogueWrite): Either[Problems, PlaceCheckService.Reclassified]
  def relocations()(using Granted.CatalogueRead): Either[Problems, Vector[GridRelocation]]
  def relocate()(using Granted.CatalogueWrite): Either[Problems, PointAreas.Count]
  def pointAreas(limit: PointAreas.Count)(using Granted.CatalogueRead): Either[Problems, PointAreas.Listing]
  def removePointAreas()(using Granted.CatalogueWrite): Either[Problems, PointAreas.Removal]

object PlaceCheckService:
  final case class Reclassified(reclassified: PointAreas.Count, merged: PointAreas.Count):
    def line: PointAreas.Text =
      PointAreas.Text.lifted(
        s"place-kind: ${PointAreas.Count.rawOf(reclassified)} place(s) reclassified, " +
          s"${PointAreas.Count.rawOf(merged)} merged into their replacement"
      )

  def relocatedLine(moved: PointAreas.Count): PointAreas.Text =
    PointAreas.Text.lifted(
      s"place-grid-point: ${PointAreas.Count.rawOf(moved)} place(s) moved from a grid square's centre " +
        "to their linked record's point"
    )

  type BudgetSeconds = BudgetSeconds.T
  object BudgetSeconds extends Newtype[Int, Pure]:
    private[catalogue] def lifted(raw: Int): BudgetSeconds = carry(raw)
    private[places] def duration(value: BudgetSeconds): Duration = Duration.ofSeconds(unwrap(value).max(0).toLong)

  type Batch = Batch.T
  object Batch extends Newtype[Int, Pure]:
    private[catalogue] def lifted(raw: Int): Batch = carry(raw)
    private[places] def rawOf(value: Batch): Int = unwrap(value).max(1)

  final case class Settings(
      extant: Year,
      kinds: Vector[Place.Kind],
      batch: Batch,
      budget: BudgetSeconds,
      tolerance: GazetteerService.ToleranceKm
  )

  trait Repository:
    def evidence(using ReadTx): Either[Problems, Vector[(PlaceReview.Evidence, Vector[PlaceReview.Candidate])]]
    def reclassified(proposals: Vector[PlaceReview.Proposal], tolerance: GazetteerService.ToleranceKm)(using
        WriteTx
    ): Either[Problems, Reclassified]
    def relocations(using ReadTx): Either[Problems, Vector[GridRelocation]]
    def relocated(moves: Vector[GridRelocation], tolerance: GazetteerService.ToleranceKm)(using
        WriteTx
    ): Either[Problems, PointAreas.Count]
    def pointAreaGroups(kinds: Vector[Place.Kind])(using ReadTx): Either[Problems, Vector[PointAreas.Group]]
    def pointAreaHolders(kinds: Vector[Place.Kind])(using ReadTx): Either[Problems, Vector[PointAreas.Listed]]
    def pointAreaSample(kinds: Vector[Place.Kind], limit: PointAreas.Count)(using
        ReadTx
    ): Either[Problems, Vector[PointAreas.Listed]]
    def removablePointAreas(kinds: Vector[Place.Kind])(using ReadTx): Either[Problems, Vector[Place.Id]]
    def removedPointAreas(ids: Vector[Place.Id], kinds: Vector[Place.Kind], tolerance: GazetteerService.ToleranceKm)(
        using WriteTx
    ): Either[Problems, PointAreas.Removal]

  def apply(transactor: Transactor, repository: Repository, settings: Settings, clock: Clock): PlaceCheckService =
    Implementation(transactor, repository, settings, clock)

  private def proposed(
      evidence: Vector[(PlaceReview.Evidence, Vector[PlaceReview.Candidate])],
      extant: Year
  ): Vector[PlaceReview.Proposal] =
    evidence.flatMap(entry => PlaceReview.propose(entry._1, entry._2, extant))

  private def added(one: PointAreas.Removal, other: PointAreas.Removal): PointAreas.Removal =
    PointAreas.Removal(
      removed = PointAreas.Count.sum(Vector(one.removed, other.removed)),
      remaining = other.remaining,
      findings = PointAreas.Count.sum(Vector(one.findings, other.findings)),
      sources = PointAreas.Count.sum(Vector(one.sources, other.sources))
    )

  final private class Implementation(transactor: Transactor, repository: Repository, settings: Settings, clock: Clock)
      extends PlaceCheckService:
    def proposals()(using Granted.CatalogueRead): Either[Problems, Vector[PlaceReview.Proposal]] =
      transactor.read(repository.evidence.map(proposed(_, settings.extant)))

    def reclassify()(using Granted.CatalogueWrite): Either[Problems, Reclassified] =
      transactor.write(
        repository.evidence.flatMap(found =>
          repository.reclassified(proposed(found, settings.extant), settings.tolerance)
        )
      )

    def relocations()(using Granted.CatalogueRead): Either[Problems, Vector[GridRelocation]] =
      transactor.read(repository.relocations)

    def relocate()(using Granted.CatalogueWrite): Either[Problems, PointAreas.Count] =
      transactor.write(repository.relocations.flatMap(repository.relocated(_, settings.tolerance)))

    def pointAreas(limit: PointAreas.Count)(using Granted.CatalogueRead): Either[Problems, PointAreas.Listing] =
      if settings.kinds.isEmpty then Right(PointAreas.Listing(PointAreas.Count.none, Vector.empty))
      else
        transactor.read(
          for
            groups <- repository.pointAreaGroups(settings.kinds)
            holders <- repository.pointAreaHolders(settings.kinds)
            sample <- repository.pointAreaSample(settings.kinds, limit)
          yield PointAreas.listing(groups, holders = holders, sample = sample, limit = limit)
        )

    def removePointAreas()(using Granted.CatalogueWrite): Either[Problems, PointAreas.Removal] =
      if settings.kinds.isEmpty then Right(PointAreas.Removal.none)
      else
        val deadline = clock.instant().plus(BudgetSeconds.duration(settings.budget))
        @tailrec
        def batches(rest: Vector[Vector[Place.Id]], done: PointAreas.Removal): Either[Problems, PointAreas.Removal] =
          rest.headOption match
            case None        => Right(done)
            case Some(batch) =>
              transactor.write(repository.removedPointAreas(batch, settings.kinds, settings.tolerance)) match
                case Left(problems) => Left(problems)
                case Right(removal) =>
                  val sofar = added(one = done, other = removal)
                  if clock.instant().isAfter(deadline) then Right(sofar) else batches(rest.drop(1), sofar)
        for
          todo <- transactor.read(repository.removablePointAreas(settings.kinds))
          removal <- batches(todo.grouped(Batch.rawOf(settings.batch)).toVector, PointAreas.Removal.none)
          left <- transactor.read(repository.removablePointAreas(settings.kinds))
        yield removal.modify(_.remaining).setTo(PointAreas.Count.lifted(left.size))

  final class InMemory(state: SharedState[CatalogueState], geometry: Event.Geometry.Codec, settings: Settings)
      extends PlaceCheckService:
    private def pointOnly(place: Place): Boolean =
      place.geometry.forall(value =>
        geometry.parse(Event.Geometry.lift.carried(value)).toOption.exists(_.kind == Event.Geometry.Shape.Kind.Point)
      )

    private def located(place: Place): Boolean = place.geometry.isDefined && pointOnly(place)

    private def listed(properties: Option[Place.Properties], key: String): Vector[String] =
      properties.toVector.flatMap(found =>
        s""""$key"\\s*:\\s*"([^"]*)"""".r
          .findFirstMatchIn(Place.Properties.rawOf(found))
          .toVector
          .flatMap(matched => Option(matched.group(1)).toVector)
          .flatMap(_.split(",").toVector.map(_.trim).filter(_.nonEmpty))
      )

    private def reviewed(current: CatalogueState, place: Place): Boolean =
      val types = listed(place.properties, "feature_types").map(PlaceReview.FeatureType.lifted).toSet
      val kind = Place.Kind.rawOf(place.kind)
      place.importSource.isEmpty && !current.overrides.exists(_.placeId == place.id) && (
        (located(place) && kind != "site" && kind != "feature") ||
          (located(place) && kind == "site" &&
            types.intersect(PlaceReview.polityTypes ++ PlaceReview.peopleTypes).nonEmpty) ||
          Place.Label.rawOf(place.label).toLowerCase(Locale.ROOT).startsWith("withdrawn")
      )

    private def evidence(current: CatalogueState): Vector[(PlaceReview.Evidence, Vector[PlaceReview.Candidate])] =
      current.places.values.toVector
        .filter(reviewed(current, _))
        .sortBy(place => Place.Id.rawOf(place.id))
        .map { place =>
          val found = PlaceReview.Evidence(
            id = place.id,
            label = place.label,
            kind = place.kind,
            featureTypes = listed(place.properties, "feature_types").map(PlaceReview.FeatureType.lifted),
            timePeriods = listed(place.properties, "time_periods").map(PlaceReview.TimePeriod.lifted),
            start = if Place.StartUnknown.rawOf(place.startUnknown) then None else place.period.start,
            end = place.period.end,
            descriptions = current.descriptions
              .filter(d => d.placeId == place.id && d.lang.exists(lang => Place.Name.Lang.rawOf(lang) == "en"))
              .map(d => PlaceReview.Description.lifted(Place.Description.Text.rawOf(d.text)))
          )
          val keys = PlaceReview.duplicateOf(place.label).toVector.flatMap(PlaceReview.duplicateKeys).toSet
          val candidates = current.places.values.toVector
            .filter(other =>
              keys.nonEmpty && other.importSource.isEmpty && keys.contains(Geocode.Key.ofLabel(other.label)) &&
                !Place.Label.rawOf(other.label).toLowerCase(Locale.ROOT).startsWith("withdrawn")
            )
            .sortBy(other => Place.Id.rawOf(other.id))
            .map(other => PlaceReview.Candidate(other.id, other.label, other.kind))
          (found, candidates)
        }

    def proposals()(using Granted.CatalogueRead): Either[Problems, Vector[PlaceReview.Proposal]] =
      Right(proposed(evidence(state.get()), settings.extant))

    private def applied(current: CatalogueState, proposal: PlaceReview.Proposal): (CatalogueState, Vector[Place.Id]) =
      proposal match
        case PlaceReview.Proposal.Reclassify(id, _, from, to, period, _, _) =>
          current.places.get(id).filter(_.kind == from) match
            case None        => (current, Vector.empty)
            case Some(place) =>
              val changed = place
                .modify(_.kind)
                .setTo(to)
                .modify(_.period)
                .setTo(period.getOrElse(place.period))
                .modify(_.startUnknown)
                .setTo(if period.isDefined then Place.StartUnknown.lifted(raw = false) else place.startUnknown)
              (current.modify(_.places).using(_.updated(id, changed)), Vector(id))
        case PlaceReview.Proposal.Merge(id, _, into, _, _, _) =>
          if !current.places.contains(id) || !current.places.contains(into) || id == into then (current, Vector.empty)
          else
            val merged = current
              .modify(_.placements)
              .using(found => found ++ found.collect { case (finding, place) if place == id => (finding, into) })
              .modify(_.links)
              .using(found => found ++ found.filter(_.placeId == id).map(_.modify(_.placeId).setTo(into)))
              .modify(_.relations)
              .using(found =>
                found ++ found
                  .filter(r => r.parentId == id && r.childId != into)
                  .map(_.modify(_.parentId).setTo(into))
              )
              .modify(_.aliases)
              .using(found => found.map((alias, place) => alias -> (if place == id then into else place)))
            val kept = PlaceCheckService
              .removed(merged, Vector(id))
              .modify(_.aliases)
              .using(_.updated(Place.Alias.Alias.lifted(Place.Id.rawOf(id)), into))
            (kept, Vector(into))
        case PlaceReview.Proposal.Review(_, _, _, _) => (current, Vector.empty)

    def reclassify()(using Granted.CatalogueWrite): Either[Problems, Reclassified] =
      CatalogueState.changed(state) { current =>
        val todo = proposed(evidence(current), settings.extant).filter(_.fixable)
        @tailrec
        def loop(
            rest: List[PlaceReview.Proposal],
            done: CatalogueState,
            touched: Vector[Place.Id],
            reclassified: Int,
            merged: Int
        ): (CatalogueState, Vector[Place.Id], Int, Int) = rest match
          case Nil              => (done, touched, reclassified, merged)
          case proposal :: tail =>
            val (next, changed) = applied(done, proposal)
            val isMerge = proposal match
              case PlaceReview.Proposal.Merge(_, _, _, _, _, _)         => true
              case PlaceReview.Proposal.Reclassify(_, _, _, _, _, _, _) => false
              case PlaceReview.Proposal.Review(_, _, _, _)              => false
            val counted = if changed.isEmpty then 0 else 1
            loop(
              tail,
              next,
              touched ++ changed,
              reclassified + (if isMerge then 0 else counted),
              merged + (if isMerge then counted else 0)
            )
        val (after, touched, reclassified, merged) = loop(todo.toList, current, Vector.empty, 0, 0)
        Right(
          (
            rematched(after, touched),
            Reclassified(
              reclassified = PointAreas.Count.lifted(reclassified),
              merged = PointAreas.Count.lifted(merged)
            )
          )
        )
      }

    private def rematched(current: CatalogueState, ids: Vector[Place.Id]): CatalogueState =
      @tailrec
      def loop(rest: List[Place.Id], done: CatalogueState): CatalogueState = rest match
        case id :: more =>
          loop(
            more,
            if done.places.contains(id) then FindingPlaces.materialise(done, id, geometry, settings.tolerance) else done
          )
        case Nil => done
      loop(ids.distinct.toList, current)

    def relocations()(using Granted.CatalogueRead): Either[Problems, Vector[GridRelocation]] = Right(Vector.empty)

    def relocate()(using Granted.CatalogueWrite): Either[Problems, PointAreas.Count] = Right(PointAreas.Count.none)

    private def kinds: Set[Place.Kind] = settings.kinds.toSet

    private def pointArea(place: Place): Boolean =
      place.importSource.isDefined &&
        Gazetteer.PointAreaSources.map(key => PointAreas.Source.lift.carried(key)).contains(sourceOf(place)) &&
        kinds.contains(place.kind) && pointOnly(place)

    private def pins(current: CatalogueState, id: Place.Id): Int =
      current.overrides.count(_.placeId == id) +
        current.attestations.count(attestation =>
          attestation.targetType == Attestation.TargetType.Place &&
            Attestation.TargetId.rawOf(attestation.targetId) == Place.Id.rawOf(id)
        )

    private def dating(place: Place): PointAreas.Dating =
      PointAreas.Dating.of(
        startUnknown = Place.StartUnknown.rawOf(place.startUnknown),
        lowerOpen = place.period.start.isEmpty,
        upperOpen = place.period.end.isEmpty
      )

    private def sourceOf(place: Place): PointAreas.Source =
      PointAreas.Source.lifted(place.importSource.fold("")(Place.ImportSource.rawOf))

    def pointAreas(limit: PointAreas.Count)(using Granted.CatalogueRead): Either[Problems, PointAreas.Listing] =
      val current = state.get()
      val areas = current.places.values.toVector.filter(pointArea).sortBy(place => Place.Id.rawOf(place.id))
      val ids = areas.map(_.id).toSet
      val groups = areas
        .groupMapReduce(place => (sourceOf(place), place.kind, dating(place)))(_ => 1)(_ + _)
        .toVector
        .map { case ((source, kind, dated), places) =>
          PointAreas.Group(source, kind, dated, PointAreas.Count.lifted(places))
        }
      def listedOf(place: Place, held: Int, alone: Int, pinned: Int): PointAreas.Listed =
        PointAreas.Listed(
          place.id,
          place.label,
          sourceOf(place),
          place.kind,
          dating(place),
          findings = PointAreas.Count.lifted(held),
          alone = PointAreas.Count.lifted(alone),
          pinned = PointAreas.Count.lifted(pinned)
        )
      val holders = areas.flatMap { place =>
        val findings = current.placements.collect { case (finding, at) if at == place.id => finding }
        val alone = findings.count(finding =>
          !current.placements.exists((other, at) => other == finding && at != place.id && !ids.contains(at))
        )
        val pinned = pins(current, place.id)
        Option.when(findings.nonEmpty || pinned > 0)(
          listedOf(place, held = findings.size, alone = alone, pinned = pinned)
        )
      }
      val sample =
        areas.take(PointAreas.Count.rawOf(limit).max(0)).map(place => listedOf(place, held = 0, alone = 0, pinned = 0))
      Right(PointAreas.listing(groups, holders = holders, sample = sample, limit = limit))

    def removePointAreas()(using Granted.CatalogueWrite): Either[Problems, PointAreas.Removal] =
      CatalogueState.changed(state) { current =>
        val ids = current.places.values.toVector
          .filter(place => pointArea(place) && pins(current, place.id) == 0)
          .map(_.id)
        val held = current.placements.filter((_, at) => ids.contains(at)).map(_._1)
        val sources = held.map(finding => finding.takeWhile(_ != '#'))
        val removed = PlaceCheckService.removed(current, ids)
        val touched = removed.placements.map(_._2).toVector
        Right(
          (
            rematched(removed, touched),
            PointAreas.Removal(
              removed = PointAreas.Count.lifted(ids.size),
              remaining = PointAreas.Count.none,
              findings = PointAreas.Count.lifted(held.size),
              sources = PointAreas.Count.lifted(sources.size)
            )
          )
        )
      }

  private def removed(current: CatalogueState, ids: Vector[Place.Id]): CatalogueState =
    val gone = ids.toSet
    current
      .modify(_.places)
      .using(_.filterNot((id, _) => gone.contains(id)))
      .modify(_.placements)
      .using(_.filterNot((_, at) => gone.contains(at)))
      .modify(_.names)
      .using(_.filterNot(n => gone.contains(n.placeId)))
      .modify(_.links)
      .using(_.filterNot(l => gone.contains(l.placeId)))
      .modify(_.descriptions)
      .using(_.filterNot(d => gone.contains(d.placeId)))
      .modify(_.types)
      .using(_.filterNot(t => gone.contains(t.placeId)))
      .modify(_.footprints)
      .using(_.filterNot(f => gone.contains(f.placeId)))
      .modify(_.relations)
      .using(_.filterNot(r => gone.contains(r.childId) || gone.contains(r.parentId)))
      .modify(_.overrides)
      .using(_.filterNot(o => gone.contains(o.placeId)))
      .modify(_.aliases)
      .using(_.filterNot((_, at) => gone.contains(at)))
