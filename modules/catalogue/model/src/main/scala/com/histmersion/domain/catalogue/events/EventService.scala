package com.histmersion
package domain.catalogue.events

import domain.catalogue.evidence.Attestation
import domain.catalogue.places.{CatalogueState, Place}
import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, Transactor, WriteTx}
import domain.kernel.entity.{Id as EntityId, IdSource}
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import kernel.Newtype
import util.data.diagnostics.Figure
import util.data.exchange.{Bundle, Carried, Kind}
import util.database.SharedState
import util.identity.{IdentityExchange, Record}
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import java.time.Clock
import java.time.temporal.ChronoUnit
import java.util.Locale

import scala.annotation.tailrec
import scala.math.{abs, cos, toRadians}

trait EventService:
  def counted: Either[Problems, Figure.Count]
  def list(query: Event.Query)(using Granted.CatalogueRead): Either[Problems, Event.Page]
  def geo(query: Event.Query, limit: Event.Geo.Limit, tolerance: EventService.GeoTolerance)(using
      Granted.CatalogueRead
  ): Either[Problems, Event.Geo.List]
  def get(id: Event.Id)(using Granted.CatalogueRead): Either[Problems, Option[Event.Entry]]
  def corrections(
      status: Option[Event.Correction.Status],
      event: Option[Event.Id],
      limit: EventService.Limit,
      offset: EventService.Offset
  )(using Granted.CatalogueRead): Either[Problems, Event.Correction.Page]
  def catalogues(installed: Vector[Event.CatalogueInfo])(using
      Granted.CatalogueRead
  ): Either[Problems, Vector[Event.CatalogueListing]]
  def leads(
      query: Event.Query,
      km: EventService.Tolerance.Km,
      years: EventService.Tolerance.Years,
      limit: EventService.Limit,
      offset: EventService.Offset
  )(using Granted.CatalogueRead): Either[Problems, Event.Lead.Page]
  def nearby(
      asked: Event.Lead.Nearby.Asked,
      settings: Event.Lead.Nearby.Settings
  ): Either[Problems, Vector[Event.Lead.Nearby]]
  def put(id: Event.Id, in: Event.Put)(using Creator)(using Granted.CatalogueWrite): Either[Problems, Event.Entry]
  def patch(id: Event.Id, p: Event.Patch)(using Creator)(using Granted.CatalogueWrite): Either[Problems, Event.Entry]
  def rename(from: Event.Id, to: Event.Id)(using Creator)(using Granted.CatalogueWrite): Either[Problems, Event.Renamed]
  def delete(id: Event.Id)(using Creator)(using Granted.CatalogueWrite): Either[Problems, Event.Id]
  def known(ids: Set[Event.Id], uids: Set[EntityId[Record]])(using
      Granted.CatalogueRead
  ): Either[Problems, Map[Event.Id, Event.Labelled]]
  def aliasMap(using Granted.CatalogueRead): Either[Problems, Map[Event.Id, Event.Id]]
  def correctionConflicts(using Granted.CatalogueRead): Either[Problems, Vector[Event.Correction]]

object EventService:
  type GeoTolerance = GeoTolerance.T
  object GeoTolerance extends Newtype[Double, Pure]:
    private[catalogue] def lifted(raw: Double): GeoTolerance = carry(raw)
    private[catalogue] def rawOf(value: GeoTolerance): Double = unwrap(value)

  type Limit = Limit.T
  object Limit extends Newtype[Int, Pure]:
    private[catalogue] def lifted(raw: Int): Limit = carry(raw)
    private[catalogue] def rawOf(value: Limit): Int = unwrap(value)

  type Offset = Offset.T
  object Offset extends Newtype[Int, Pure]:
    private[catalogue] def counted(raw: Int): Offset = carry(raw)
    private[catalogue] def rawOf(value: Offset): Int = unwrap(value)

  object Tolerance:
    type Km = Km.T
    object Km extends Newtype[Double, Pure]:
      private[catalogue] def lifted(raw: Double): Km = carry(raw)
      private[catalogue] def rawOf(value: Km): Double = unwrap(value)

    type Years = Years.T
    object Years extends Newtype[Long, Pure]:
      private[catalogue] def lifted(raw: Long): Years = carry(raw)
      private[catalogue] def rawOf(value: Years): Long = unwrap(value)

  final case class Proximity(
      linksKm: Tolerance.Km,
      linksYears: Tolerance.Years,
      findingsLimit: Limit,
      leadsKm: Tolerance.Km,
      leadsYears: Tolerance.Years
  )

  trait Repository:
    def counted(using ReadTx): Either[Problems, Figure.Count]
    def list(query: Event.Query, sources: Event.Query.SourceFilter)(using ReadTx): Either[Problems, Event.Page]
    def geo(
        query: Event.Query,
        sources: Event.Query.SourceFilter,
        limit: Event.Geo.Limit,
        tolerance: GeoTolerance
    )(using ReadTx): Either[Problems, Event.Geo.List]
    def get(id: Event.Id)(using ReadTx): Either[Problems, Option[Event.Entry]]
    def corrections(
        status: Option[Event.Correction.Status],
        event: Option[Event.Id],
        limit: Limit,
        offset: Offset
    )(using ReadTx): Either[Problems, Event.Correction.Page]
    def leads(
        query: Event.Query,
        sources: Event.Query.SourceFilter,
        km: Tolerance.Km,
        years: Tolerance.Years,
        limit: Limit,
        offset: Offset
    )(using ReadTx): Either[Problems, Event.Lead.Page]
    def nearby(asked: Event.Lead.Nearby.Asked, settings: Event.Lead.Nearby.Settings)(using
        ReadTx
    ): Either[Problems, Vector[Event.Lead.Nearby]]
    def renamedTo(id: Event.Id)(using ReadTx): Either[Problems, Option[Event.Id]]
    def exists(id: Event.Id)(using ReadTx): Either[Problems, Boolean]
    def missing(references: Vector[Event.Link])(using ReadTx): Either[Problems, Vector[Event.Link]]
    def put(id: Event.Id, in: Event.Put, at: Event.CreatedAt)(using WriteTx, Creator): Either[Problems, Unit]
    def patch(id: Event.Id, p: Event.Patch)(using WriteTx): Either[Problems, Unit]
    def rename(from: Event.Id, to: Event.Id)(using WriteTx): Either[Problems, Unit]
    def delete(id: Event.Id)(using WriteTx): Either[Problems, Boolean]
    def upstreamOf(id: Event.Id)(using ReadTx): Either[Problems, Option[Event.CatalogueRecord]]
    def storedCatalogues(using ReadTx): Either[Problems, Vector[(Event.Catalogue, Event.CatalogueListing.Records)]]
    def correctionsOf(id: Event.Id)(using ReadTx): Either[Problems, Vector[Event.Correction]]
    def writeCorrections(
        id: Event.Id,
        writes: Vector[Event.Correction.Write],
        upstream: Event.Catalogue,
        at: Event.Correction.CreatedAt
    )(using WriteTx, Creator): Either[Problems, Unit]
    def conflicts(using ReadTx): Either[Problems, Vector[Event.Correction]]
    def known(ids: Set[Event.Id], uids: Set[EntityId[Record]])(using
        ReadTx
    ): Either[Problems, Map[Event.Id, Event.Labelled]]
    def aliases(using ReadTx): Either[Problems, Map[Event.Id, Event.Id]]

  def apply(
      transactor: Transactor,
      repository: Repository,
      sources: Event.Query.SourceFilter,
      catalogues: Vector[Event.CatalogueInfo],
      geometry: Event.Geometry.Codec,
      clock: Clock
  ): EventService =
    Implementation(
      transactor = transactor,
      repository = repository,
      sources = sources,
      catalogues = catalogues,
      geometry = geometry,
      clock = clock
    )

  private[catalogue] def checkedGeometry(
      in: Option[Event.Geometry],
      geometry: Event.Geometry.Codec
  ): Either[Problems, Unit] =
    in match
      case None           => Right(())
      case Some(document) =>
        geometry.parse(document) match
          case Right(_)       => Right(())
          case Left(problems) => Left(problems.map(_ => Event.Problem.MalformedGeometry))

  private[catalogue] def checkedPatch(p: Event.Patch, geometry: Event.Geometry.Codec): Either[Problems, Unit] =
    NonEmptyVector
      .from(p.duplicates)
      .toLeft(())
      .flatMap(_ => checkedGeometry(p.geometry.flatMap(Event.Patch.Change.kept), geometry))

  private[catalogue] def unknown(references: Vector[Event.Link]): Either[Problems, Unit] =
    NonEmptyVector
      .from(references.map {
        case Event.Link.ToPlace(id) => Event.Problem.UnknownPlace(id)
        case Event.Link.ToEvent(id) => Event.Problem.UnknownEvent(id)
      })
      .toLeft(())

  private def secondOf(clock: Clock): String = clock.instant().truncatedTo(ChronoUnit.SECONDS).toString

  private[catalogue] def createdAt(clock: Clock): Event.CreatedAt =
    Event.CreatedAt.lifted(secondOf(clock))

  private[catalogue] def retrievedAt(clock: Clock): Event.CatalogueRef.RetrievedAt =
    Event.CatalogueRef.RetrievedAt.lifted(secondOf(clock))

  private[catalogue] def correctedAt(clock: Clock): Event.Correction.CreatedAt =
    Event.Correction.CreatedAt.lifted(secondOf(clock))

  private[catalogue] def geometryIn(s: CatalogueState, event: Event): Option[Event.Geometry] =
    event.geometry.orElse(
      event.placeId.flatMap(id =>
        s.overrides
          .find(_.placeId == id)
          .flatMap(_.point)
          .orElse(s.places.get(id).flatMap(_.geometry))
          .map(value => Event.Geometry.lifted(Place.Geometry.rawOf(value)))
      )
    )

  private[catalogue] def shapeIn(
      s: CatalogueState,
      event: Event,
      codec: Event.Geometry.Codec
  ): Either[Problems, Option[Event.Geometry.Shape]] =
    geometryIn(s, event) match
      case Some(document) => codec.parse(document).map(Some(_))
      case None           => Right(None)

  private[catalogue] def nearbyIn(
      s: CatalogueState,
      event: Event,
      shape: Option[Event.Geometry.Shape],
      km: Tolerance.Km,
      years: Tolerance.Years
  ): Vector[Event.FindingRef] =
    val radius = Tolerance.Km.rawOf(km)
    val margin = Tolerance.Years.rawOf(years)
    val found = for
      anchor <- shape.flatMap(_.anchor).toVector
      (start, end) <- event.timeSpan.outer.toVector
      finding <- s.eventFindings
      point <- finding.point.toVector
      first <- finding.period.start.toVector
      last <- finding.period.end.toVector
      if first.rawValue <= end.rawValue + margin && last.rawValue >= start.rawValue - margin
      dy = radius / 111.32
      dx = dy / cos(toRadians(Place.Lat.rawOf(anchor.lat))).max(0.05)
      if abs(Place.Lat.rawOf(point.lat) - Place.Lat.rawOf(anchor.lat)) <= dy &&
        abs(Place.Lon.rawOf(point.lon) - Place.Lon.rawOf(anchor.lon)) <= dx
      distance = Geodesy.distance(from = anchor, to = point)
      if Event.FindingRef.Km.rawOf(distance) <= radius
    yield Event.FindingRef(
      id = finding.id,
      citekey = finding.citekey,
      claim = finding.claim,
      km = distance,
      yearGap = Event.FindingRef.YearGap.lifted(
        (first.rawValue - end.rawValue).max(start.rawValue - last.rawValue).max(0L)
      ),
      periodStart = Some(first),
      periodEnd = Some(last)
    )
    found.sortBy(value =>
      (
        Event.FindingRef.YearGap.rawOf(value.yearGap),
        Event.FindingRef.Km.rawOf(value.km),
        Event.FindingRef.Id.rawOf(value.id)
      )
    )

  private[catalogue] def nearFindingsIn(
      s: CatalogueState,
      codec: Event.Geometry.Codec,
      id: Event.Id,
      km: Tolerance.Km,
      years: Tolerance.Years,
      limit: Limit
  ): Either[Problems, Vector[Event.FindingRef]] =
    val current = s.eventAliases.get(Event.Id.rawOf(id)).getOrElse(id)
    s.events.get(current) match
      case None        => Right(Vector.empty)
      case Some(event) =>
        shapeIn(s, event, codec).map(shape =>
          shape.toVector.flatMap(found => nearbyIn(s, event, Some(found), km, years)).take(Limit.rawOf(limit).max(1))
        )

  private[catalogue] def checkedAt(clock: Clock): Event.Correction.CheckedAt =
    Event.Correction.CheckedAt.lifted(secondOf(clock))

  private[catalogue] def upstreamIn(s: CatalogueState, id: Event.Id): Option[Event.CatalogueRecord] =
    s.events.get(id).flatMap(_.catalogue).flatMap { catalogue =>
      val records = s.catalogueRecords.getOrElse(id, Vector.empty).filter(_.provider == catalogue)
      Event.CatalogueRecord
        .owner(id, catalogue, records.map(_.key))
        .flatMap(key => records.find(_.key == key))
    }

  private[catalogue] def correctionsWritten(
      s: CatalogueState,
      id: Event.Id,
      writes: Vector[Event.Correction.Write],
      upstream: Event.Catalogue,
      at: Event.Correction.CreatedAt,
      updated: Bundle.Time
  ): CatalogueState =
    val target = Event.Correction.TargetId.of(id)
    def own(correction: Event.Correction, field: Event.Correction.Field): Boolean =
      correction.targetKind == Event.Correction.TargetKind.Event && correction.targetId == target &&
        correction.field == field
    @tailrec
    def loop(rest: List[Event.Correction.Write], corrections: Vector[Event.Correction], last: Long): CatalogueState =
      rest match
        case Nil =>
          s.modify(_.corrections)
            .setTo(corrections)
            .modify(_.correctionTimes)
            .using(times =>
              corrections.foldLeft(times)((kept, correction) =>
                if s.corrections.find(_.id == correction.id).contains(correction) then kept
                else kept.updated(correction.id, updated)
              )
            )
            .modify(_.lastCorrectionId)
            .setTo(CatalogueState.LastCorrectionId.counted(last))
        case Event.Correction.Write.Drop(field) :: tail =>
          loop(tail, corrections.filterNot(own(_, field)), last)
        case Event.Correction.Write.Upsert(value, upstreamValue) :: tail =>
          corrections.indexWhere(own(_, value.field)) match
            case -1 =>
              val next = last + 1L
              val created = Event.Correction(
                id = Event.Correction.Id.lifted(next),
                targetKind = Event.Correction.TargetKind.Event,
                targetId = target,
                value = value,
                upstream = Some(upstream),
                upstreamValue = upstreamValue,
                upstreamNow = None,
                status = Event.Correction.Status.Active,
                label = None,
                createdAt = at,
                checkedAt = None
              )
              loop(tail, corrections :+ created, next)
            case at =>
              val updated = corrections(at)
                .modify(_.value)
                .setTo(value)
                .modify(_.upstream)
                .setTo(Some(upstream))
                .modify(_.upstreamValue)
                .setTo(upstreamValue)
                .modify(_.upstreamNow)
                .setTo(None)
                .modify(_.status)
                .setTo(Event.Correction.Status.Active)
                .modify(_.checkedAt)
                .setTo(None)
              loop(tail, corrections.updated(at, updated), last)
    val highest = s.corrections.map(c => Event.Correction.Id.rawOf(c.id)).maxOption.getOrElse(0L)
    loop(writes.toList, s.corrections, highest.max(CatalogueState.LastCorrectionId.rawOf(s.lastCorrectionId)))

  private[catalogue] def settledEvent(s: CatalogueState, event: Event): Event =
    val attested = event.citekey.isDefined || s.attestations.exists(
      _.targets(Attestation.TargetType.Event, Attestation.TargetId.lifted(Event.Id.rawOf(event.id)))
    )
    event
      .modify(_.tier)
      .setTo(if attested then Event.Tier.Attested else Event.Tier.Catalogue)
      .modify(_.precision)
      .setTo(EventPrecision.of(EventPrecision.uncertainty(event.timeSpan, event.plusMinus)))
      .modify(_.scale)
      .setTo(
        EventScale.effective(
          stated = Option.when(event.scaleStated == Event.ScaleStated.Stated)(event.scale),
          kind = event.kind,
          hasParent = EventScale.HasParent.lifted(event.parentId.isDefined),
          placeKind = event.placeId.flatMap(s.places.get).map(_.kind),
          geometryType = event.geometry.flatMap(EventScale.geometryTypeOf)
        )
      )

  private[catalogue] def settled(s: CatalogueState, id: Event.Id): CatalogueState =
    s.modify(_.events).using(_.updatedWith(id)(_.map(settledEvent(s, _))))

  private[catalogue] def renamed(
      s: CatalogueState,
      fromId: Event.Id,
      to: Event.Id,
      touched: Carried.Mark => Carried.Mark,
      aliased: Option[Bundle.Time]
  ): CatalogueState =
    def ren(i: Event.Id): Event.Id = if i == fromId then to else i
    s
      .modify(_.events)
      .using(
        _.map((k, v) =>
          ren(k) -> v
            .modify(_.id)
            .setTo(ren(v.id))
            .modify(_.parentId)
            .using(_.map(p => if p == fromId then to else p))
        )
      )
      .modify(_.eventUids)
      .using(_.map((k, uid) => ren(k) -> uid))
      .modify(_.eventMarks)
      .using(_.map((k, mark) => ren(k) -> (if k == fromId then touched(mark) else mark)))
      .modify(_.eventDatings)
      .using(_.map(d => d.modify(_.eventId).setTo(ren(d.eventId))))
      .modify(_.eventEdges)
      .using(_.map(e => e.modify(_.srcId).setTo(ren(e.srcId)).modify(_.dstId).setTo(ren(e.dstId))))
      .modify(_.eventParticipants)
      .using(_.map(p => p.modify(_.eventId).setTo(ren(p.eventId))))
      .modify(_.attestations)
      .using(
        _.map(a =>
          if a.targets(Attestation.TargetType.Event, Attestation.TargetId.lifted(Event.Id.rawOf(fromId))) then
            a.modify(_.targetId).setTo(Attestation.TargetId.lifted(Event.Id.rawOf(to)))
          else a
        )
      )
      .modify(_.corrections)
      .using(
        _.map(c =>
          if c.targetKind == Event.Correction.TargetKind.Event && c.targetId == Event.Correction.TargetId.of(fromId)
          then c.modify(_.targetId).setTo(Event.Correction.TargetId.of(to))
          else c
        )
      )
      .modify(_.catalogueRefs)
      .using(_.map((k: Event.Id, v: Vector[Event.CatalogueRef]) => ren(k) -> v))
      .modify(_.catalogueRecords)
      .using(_.map((k: Event.Id, v: Vector[Event.CatalogueRecord]) => ren(k) -> v))
      .modify(_.candidates)
      .using(_.map((k: Event.Id, v: Vector[Event.Candidate]) => ren(k) -> v.map(_.modify(_.eventId).setTo(ren(k)))))
      .modify(_.candidateTimes)
      .using(_.map((key, time) => (ren(key._1) -> key._2) -> time))
      .modify(_.eventCheckTimes)
      .using(_.map((id, time) => ren(id) -> time))
      .modify(_.linkChecks)
      .using(_.map(ren))
      .modify(_.eventAliasTimes)
      .using(times => aliased.fold(times)(at => times.updated(fromId, at)))
      .modify(_.eventAliases)
      .setTo(
        (s.eventAliases - Event.Id.rawOf(to)).map((a, t) => a -> ren(t)) + (Event.Id.rawOf(fromId) -> to)
      )

  private[catalogue] def deleted(s: CatalogueState, id: Event.Id): CatalogueState =
    val target = Event.Correction.TargetId.of(id)
    val children = s.events.values.filter(_.parentId.contains(id)).map(_.id).toSet
    val removed = s
      .modify(_.events)
      .using(events =>
        (events - id).map((key, event) =>
          key -> (if children.contains(key) then event.modify(_.parentId).setTo(None) else event)
        )
      )
      .modify(_.eventUids)
      .using(_ - id)
      .modify(_.eventDatings)
      .using(_.filterNot(_.eventId == id))
      .modify(_.eventEdges)
      .using(_.filterNot(edge => edge.srcId == id || edge.dstId == id))
      .modify(_.eventParticipants)
      .using(_.filterNot(_.eventId == id))
      .modify(_.eventAliases)
      .using(_.filterNot((_, current) => current == id))
      .modify(_.corrections)
      .using(_.filterNot(c => c.targetKind == Event.Correction.TargetKind.Event && c.targetId == target))
      .modify(_.catalogueRefs)
      .using(_ - id)
      .modify(_.catalogueRecords)
      .using(_ - id)
      .modify(_.candidates)
      .using(_ - id)
      .modify(_.linkChecks)
      .using(_ - id)
    removed
      .modify(_.events)
      .using(_.map((key, event) => key -> (if children.contains(key) then settledEvent(removed, event) else event)))

  final private class Implementation(
      transactor: Transactor,
      repository: Repository,
      sources: Event.Query.SourceFilter,
      catalogues: Vector[Event.CatalogueInfo],
      geometry: Event.Geometry.Codec,
      clock: Clock
  ) extends EventService:
    def list(query: Event.Query)(using grant: Granted.CatalogueRead): Either[Problems, Event.Page] =
      transactor.read(repository.list(query.normalized, sources))

    def counted: Either[Problems, Figure.Count] = transactor.read(repository.counted)

    def geo(query: Event.Query, limit: Event.Geo.Limit, tolerance: GeoTolerance)(using
        grant: Granted.CatalogueRead
    ): Either[Problems, Event.Geo.List] =
      transactor.read(repository.geo(query.normalized, sources, limit, tolerance))

    def get(id: Event.Id)(using grant: Granted.CatalogueRead): Either[Problems, Option[Event.Entry]] =
      entryOf(id)

    private def entryOf(id: Event.Id): Either[Problems, Option[Event.Entry]] =
      transactor.read(repository.renamedTo(id).flatMap(current => repository.get(current.getOrElse(id))))

    def corrections(
        status: Option[Event.Correction.Status],
        event: Option[Event.Id],
        limit: Limit,
        offset: Offset
    )(using grant: Granted.CatalogueRead): Either[Problems, Event.Correction.Page] =
      transactor.read(repository.corrections(status, event, limit, offset))

    def catalogues(installed: Vector[Event.CatalogueInfo])(using
        grant: Granted.CatalogueRead
    ): Either[Problems, Vector[Event.CatalogueListing]] =
      transactor
        .read(repository.storedCatalogues)
        .map(stored => Event.CatalogueListing.of(installed = installed, configured = catalogues, stored = stored))

    def leads(
        query: Event.Query,
        km: Tolerance.Km,
        years: Tolerance.Years,
        limit: Limit,
        offset: Offset
    )(using grant: Granted.CatalogueRead): Either[Problems, Event.Lead.Page] =
      transactor.read(repository.leads(query.normalized, sources, km, years, limit, offset))

    def nearby(
        asked: Event.Lead.Nearby.Asked,
        settings: Event.Lead.Nearby.Settings
    ): Either[Problems, Vector[Event.Lead.Nearby]] =
      if asked.citekeys.isEmpty then Right(Vector.empty)
      else
        transactor
          .read(repository.nearby(asked, settings))
          .map(Event.Lead.Nearby.chosen(_, asked.text, settings))

    private def current(id: Event.Id)(using ReadTx): Either[Problems, Event.Id] =
      repository.renamedTo(id).map(_.getOrElse(id))

    private def entryAfter(written: Either[Problems, Event.Id]): Either[Problems, Event.Entry] =
      written.flatMap(id =>
        entryOf(id).flatMap {
          case Some(entry) => Right(entry)
          case None        => Left(NonEmptyVector.one(Event.Problem.Missing(id)))
        }
      )

    private def recordCorrections(id: Event.Id, stated: Vector[Event.Correction.Value])(using
        WriteTx,
        Creator
    ): Either[Problems, Unit] =
      repository.upstreamOf(id).flatMap {
        case None         => Right(())
        case Some(record) =>
          Event.Correction
            .written(
              stated = stated,
              upstream = Event.Correction.Value.upstreamOf(record, geometry),
              codec = geometry
            )
            .flatMap(writes =>
              repository.writeCorrections(id, writes, record.provider, EventService.correctedAt(clock))
            )
      }

    def put(id: Event.Id, in: Event.Put)(using
        creator: Creator
    )(using
        grant: Granted.CatalogueWrite
    ): Either[Problems, Event.Entry] =
      val kept = in.lastOfEach
      entryAfter(
        EventService
          .checkedGeometry(kept.geometry, geometry)
          .flatMap(_ =>
            transactor.write(
              for
                to <- current(id)
                missing <- repository.missing(kept.references.filterNot(_ == Event.Link.ToEvent(to)))
                _ <- EventService.unknown(missing)
                _ <- repository.put(to, kept, EventService.createdAt(clock))
                _ <- recordCorrections(to, kept.stated)
              yield to
            )
          )
      )

    def patch(id: Event.Id, p: Event.Patch)(using
        creator: Creator
    )(using
        grant: Granted.CatalogueWrite
    ): Either[Problems, Event.Entry] =
      entryAfter(
        EventService
          .checkedPatch(p, geometry)
          .flatMap(_ =>
            transactor.write(
              for
                to <- current(id)
                found <- repository.exists(to)
                _ <- if found then Right(()) else Left(NonEmptyVector.one(Event.Problem.Missing(to)))
                missing <- repository.missing(p.references.filterNot(_ == Event.Link.ToEvent(to)))
                _ <- EventService.unknown(missing)
                _ <- repository.patch(to, p)
                _ <- recordCorrections(to, p.stated)
              yield to
            )
          )
      )

    def rename(from: Event.Id, to: Event.Id)(using
        creator: Creator
    )(using
        grant: Granted.CatalogueWrite
    ): Either[Problems, Event.Renamed] =
      transactor.write(
        for
          moved <- current(from)
          movedExists <- repository.exists(moved)
          _ <- if movedExists then Right(()) else Left(NonEmptyVector.one(Event.Problem.Missing(moved)))
          taken <- repository.exists(to)
          _ <- if taken then Left(NonEmptyVector.one(Event.Problem.AlreadyExists(to))) else Right(())
          aliasOf <- repository.renamedTo(to)
          _ <- aliasOf.filter(_ != moved) match
            case Some(other) => Left(NonEmptyVector.one(Event.Problem.Aliased(id = to, current = other)))
            case None        => Right(())
          _ <- repository.rename(from = moved, to = to)
        yield Event.Renamed(from = moved, to = to)
      )

    def delete(id: Event.Id)(using creator: Creator)(using grant: Granted.CatalogueWrite): Either[Problems, Event.Id] =
      transactor.write(
        for
          to <- current(id)
          had <- repository.delete(to)
          _ <- if had then Right(()) else Left(NonEmptyVector.one(Event.Problem.Missing(to)))
        yield to
      )

    def known(ids: Set[Event.Id], uids: Set[EntityId[Record]])(using
        grant: Granted.CatalogueRead
    ): Either[Problems, Map[Event.Id, Event.Labelled]] =
      transactor.read(repository.known(ids, uids))

    def aliasMap(using grant: Granted.CatalogueRead): Either[Problems, Map[Event.Id, Event.Id]] =
      transactor.read(repository.aliases)

    def correctionConflicts(using grant: Granted.CatalogueRead): Either[Problems, Vector[Event.Correction]] =
      transactor.read(repository.conflicts)

  final class InMemory(
      state: SharedState[CatalogueState],
      geometry: Event.Geometry.Codec,
      proximity: Proximity,
      clock: Clock,
      ids: IdSource,
      catalogues: Vector[Event.CatalogueInfo] = Vector.empty,
      sources: Event.Query => Option[Vector[Event.Citekey]] = _ => None,
      source: Event.Citekey => Option[(Option[Event.SourceRef.Title], Option[Year])] = _ => None,
      exchange: Option[Carried.Site] = None,
      identities: Option[IdentityExchange] = None
  ) extends EventService:
    private def catalogue: CatalogueState = state.get()

    private def events: Vector[Event] = catalogue.events.values.toVector

    def counted: Either[Problems, Figure.Count] = Right(Figure.Count.size(catalogue.events))

    private def selected(query: Event.Query): Vector[Event] = {
      val keys = sources(query)
      val filter = query.filter
      events.filter { event =>
        val inPeriod = event.timeSpan.outer.forall((a, b) =>
          filter.to.forall(to => a.rawValue <= to.rawValue) && filter.from.forall(from => b.rawValue >= from.rawValue)
        )
        val titleOk = filter.title.forall(t =>
          Event.Label
            .rawOf(event.label)
            .toLowerCase(Locale.ROOT)
            .contains(Event.Query.Filter.Title.rawOf(t).toLowerCase(Locale.ROOT))
        )
        val textOk = query.text.forall(t =>
          val needle = Event.Query.Text.rawOf(t).toLowerCase(Locale.ROOT)
          Event.Label.rawOf(event.label).toLowerCase(Locale.ROOT).contains(needle) ||
          event.description.exists(d => Event.Description.rawOf(d).toLowerCase(Locale.ROOT).contains(needle))
        )
        val kindOk = EventTaxonomy.condition(query.kind).forall { cond =>
          val kind = Event.Kind.rawOf(EventTaxonomy.canonical(event.kind))
          val inside = cond.kinds.exists(k => Event.Kind.rawOf(k) == kind)
          if EventTaxonomy.Condition.Negated.rawOf(cond.negate) then !inside else inside
        }
        val historicityOk = query.historicity.forall(h =>
          Event.Historicity.rawOf(event.historicity).toLowerCase(Locale.ROOT) ==
            Event.Query.Historicity.rawOf(h).trim.toLowerCase(Locale.ROOT)
        )
        val placeOk = query.placeId.forall(p => event.placeId.contains(p))
        val tierOk = query.tier.forall(t =>
          Event.Tier.rawOf(event.tier).toLowerCase(Locale.ROOT) ==
            Event.Query.Tier.rawOf(t).trim.toLowerCase(Locale.ROOT)
        )
        val restOk = textOk && kindOk && historicityOk && placeOk && tierOk
        keys match
          case Some(found) =>
            val inSources =
              event.citekey.exists(ck => found.contains(ck)) ||
                catalogue.attestations.exists(a =>
                  a.targets(Attestation.TargetType.Event, Attestation.TargetId.lifted(Event.Id.rawOf(event.id))) &&
                    found.contains(a.citekey)
                )
            val selectedClause = inSources && inPeriod && titleOk
            val clause =
              if query.context == Event.Query.Context.On then
                selectedClause ||
                (Event.Tier.rawOf(event.tier) == Event.Tier.rawOf(Event.Tier.Catalogue) && inPeriod && titleOk)
              else selectedClause
            clause && restOk
          case None => inPeriod && titleOk && restOk
      }
    }

    private def geometryOf(event: Event): Option[Event.Geometry] = EventService.geometryIn(catalogue, event)

    private def prepared(query: Event.Query): Either[Problems, Vector[(Event, Option[Event.Geometry.Shape])]] =
      val result = Vector.newBuilder[(Event, Option[Event.Geometry.Shape])]
      val rows = selected(query.normalized).iterator
      var problems: Option[Problems] = None
      while rows.hasNext && problems.isEmpty do
        val event = rows.next()
        val parsed: Either[Problems, Option[Event.Geometry.Shape]] = geometryOf(event) match
          case Some(document) => geometry.parse(document).map(Some(_))
          case None           => Right(None)
        parsed match
          case Left(found)  => problems = Some(found)
          case Right(shape) =>
            if query.area.forall(area => shape.exists(_.overlaps(area))) then result += ((event, shape))
      problems.toLeft(result.result())

    private def shapeOf(event: Event): Either[Problems, Option[Event.Geometry.Shape]] =
      EventService.shapeIn(catalogue, event, geometry)

    private def outlines(
        rows: Vector[Event],
        tolerance: GeoTolerance
    ): Either[Problems, Map[Event.Id, Event.Geo.Outline]] =
      val result = Map.newBuilder[Event.Id, Event.Geo.Outline]
      val iterator = rows.iterator
      var problems: Option[Problems] = None
      while iterator.hasNext && problems.isEmpty do
        val event = iterator.next()
        val document = event.geometry.orElse(event.placeId.flatMap { id =>
          catalogue.places
            .get(id)
            .flatMap(place => catalogue.clippedPlaceGeometry.get(id).orElse(place.geometry))
            .map(value => Event.Geometry.lifted(Place.Geometry.rawOf(value)))
        })
        document.map(value => geometry.outline(value, tolerance)) match
          case None                 => ()
          case Some(Left(found))    => problems = Some(found)
          case Some(Right(outline)) =>
            val _ = result += ((event.id, outline))
      problems.toLeft(result.result())

    private def nearby(
        event: Event,
        shape: Option[Event.Geometry.Shape],
        km: Tolerance.Km,
        years: Tolerance.Years
    ): Vector[Event.FindingRef] = EventService.nearbyIn(catalogue, event, shape, km, years)

    private def ordered(rows: Vector[Event]): Vector[Event] =
      rows.sortBy(event =>
        (
          event.timeSpan.startOrder,
          Event.Label.rawOf(event.label),
          Event.Id.rawOf(event.id)
        )
      )

    private def paged(rows: Vector[Event], limit: Option[Event.Query.Filter.Limit], offset: Int): Event.Page = {
      val total = rows.size
      val size = limit.map(Event.Query.Filter.Limit.rawOf(_)).filter(_ > 0).getOrElse(50).max(1)
      val from = offset.max(0)
      val page = ordered(rows).drop(from).take(size)
      val nextFrom = from.toLong + size
      val next = Option.when(nextFrom < total)(nextFrom.toInt)
      Event.Page(
        total = Event.Page.Total.counted(total),
        events = page,
        offset = Event.Page.Offset.counted(from),
        next = next.map(Event.Page.Offset.counted(_))
      )
    }

    def list(query: Event.Query)(using grant: Granted.CatalogueRead): Either[Problems, Event.Page] =
      prepared(query).map(rows =>
        paged(
          rows.map(_._1),
          query.filter.limit,
          query.filter.offset.map(Event.Query.Filter.Offset.rawOf(_)).getOrElse(0)
        )
      )

    def geo(query: Event.Query, limit: Event.Geo.Limit, tolerance: GeoTolerance)(using
        grant: Granted.CatalogueRead
    ): Either[Problems, Event.Geo.List] =
      prepared(query).flatMap { rows =>
        def preciseEnough(event: Event): Boolean =
          event.precision == Event.Precision.Precise || event.precision == Event.Precision.Approximate
        val shapes = rows.map((event, shape) => event.id -> shape).toMap
        def anchorOf(event: Event): Option[Place.Point] = shapes.get(event.id).flatten.flatMap(_.anchor)
        val listed = ordered(rows.map(_._1))
        val size = Event.Geo.Limit.rawOf(limit).max(1)
        val placed =
          listed.filter(preciseEnough).flatMap(event => anchorOf(event).map(point => (event, point))).take(size)
        val unplaced = listed.count(e => anchorOf(e).isEmpty && preciseEnough(e))
        val imprecise = listed.count(e => geometryOf(e).isDefined && !preciseEnough(e))
        val regional = placed
          .map(_._1)
          .filter(event => event.scale == Event.Scale.Regional && shapes.get(event.id).flatten.exists(_.hasOutline))
        outlines(regional, tolerance).map { projected =>
          Event.Geo.List(
            events = placed.map((event, point) =>
              Event.Geo(
                event = event,
                lat = point.lat,
                lon = point.lon,
                anchor =
                  if event.geometry.isDefined then Event.Geo.Anchor.OwnGeometry else Event.Geo.Anchor.PlaceGeometry,
                placeLabel = event.placeId.flatMap(p => catalogue.places.get(p).map(_.label)),
                outline = projected.get(event.id),
                size = EventLeads.size(
                  catalogue.catalogueRefs
                    .getOrElse(event.id, Vector.empty)
                    .flatMap(_.vei)
                    .maxOption
                    .map(Event.CatalogueRef.Vei.rawOf),
                  catalogue.catalogueRefs
                    .getOrElse(event.id, Vector.empty)
                    .flatMap(_.magnitude)
                    .maxOption
                    .map(Event.CatalogueRef.Magnitude.rawOf)
                ),
                dating = EventPrecision.note(event.central, event.plusMinus, event.datingMethod)
              )
            ),
            unplaced = Event.Geo.List.Unplaced.counted(unplaced),
            imprecise = Event.Geo.List.Imprecise.counted(imprecise)
          )
        }
      }

    def get(id: Event.Id)(using grant: Granted.CatalogueRead): Either[Problems, Option[Event.Entry]] =
      entryOf(id)

    private def entryOf(id: Event.Id): Either[Problems, Option[Event.Entry]] = {
      val current = catalogue.eventAliases.get(Event.Id.rawOf(id)).getOrElse(id)
      catalogue.events.get(current) match
        case None        => Right(None)
        case Some(event) =>
          shapeOf(event).map { shape =>
            val named =
              event.modify(_.names).using(_.filterNot(n => Event.Names.rawOf(n) == Event.Label.rawOf(event.label)))
            Some(
              Event.Entry(
                event = named,
                parent = event.parentId.flatMap(p => catalogue.events.get(p)),
                children = ordered(events.filter(_.parentId.contains(current))),
                datings = catalogue.eventDatings.filter(_.eventId == current).sortBy(_.citekey),
                edges = catalogue.eventEdges
                  .filter(e => e.srcId == current || e.dstId == current)
                  .sortBy(e => (e.kind, e.srcId, e.dstId)),
                participants = catalogue.eventParticipants.filter(_.eventId == current).sortBy(p => (p.role, p.actor)),
                corrections = catalogue.corrections
                  .filter(c =>
                    c.targetKind == Event.Correction.TargetKind.Event &&
                      c.targetId == Event.Correction.TargetId.of(current)
                  )
                  .sortBy(c => (c.field.wire, c.id)),
                catalogueRefs = catalogue.catalogueRefs
                  .getOrElse(current, Vector.empty)
                  .sortBy(row => (row.provider, row.providerId)),
                sources = attestingSources(current),
                findings = nearby(event, shape, proximity.linksKm, proximity.linksYears)
                  .take(Limit.rawOf(proximity.findingsLimit).max(1)),
                candidates = catalogue.candidates
                  .getOrElse(current, Vector.empty)
                  .filter(_.status == Event.Candidate.Status.Proposed)
                  .sortBy(c => (-Event.Candidate.Score.rawOf(c.score), c.citekey)),
                lead = EventLeads.of(leadFacts(event, shape, proximity.leadsKm, proximity.leadsYears)),
                articles = Vector.empty,
                media = Vector.empty
              )
            )
          }
    }

    private def orderedCorrections(rows: Vector[Event.Correction]): Vector[Event.Correction] =
      rows.sortBy(c => (c.status != Event.Correction.Status.Conflict, c.targetId, c.field.wire, c.id))

    private def attestingSources(id: Event.Id): Vector[Event.SourceRef] =
      catalogue.events.get(id).toVector.flatMap { event =>
        val own = event.citekey.toVector.flatMap { ck =>
          source(ck).map((title, year) =>
            Event.SourceRef(
              citekey = ck,
              title = title,
              year = year,
              via = Event.SourceRef.Via.lifted("citekey"),
              quote = None
            )
          )
        }
        val att =
          catalogue.attestations
            .filter(_.targets(Attestation.TargetType.Event, Attestation.TargetId.lifted(Event.Id.rawOf(id))))
            .sortBy(a => (a.citekey, Attestation.Id.rawOf(a.id)))
            .distinctBy(_.citekey)
            .flatMap { attestation =>
              val ck = attestation.citekey
              source(ck)
                .map((title, year) =>
                  Event.SourceRef(
                    citekey = ck,
                    title = title,
                    year = year,
                    via = Event.SourceRef.Via.lifted("attestation"),
                    quote = attestation.quote.map(q => Event.SourceRef.Quote.lifted(Attestation.Quote.rawOf(q)))
                  )
                )
            }
        own ++ att.filterNot(a => own.exists(_.citekey == a.citekey))
      }

    private def leadFacts(
        event: Event,
        shape: Option[Event.Geometry.Shape],
        km: Tolerance.Km,
        years: Tolerance.Years
    ): EventLeads.Facts =
      val refs = catalogue.catalogueRefs.getOrElse(event.id, Vector.empty)
      val candidates = catalogue.candidates.getOrElse(event.id, Vector.empty)
      EventLeads.Facts(
        eventId = event.id,
        label = event.label,
        kind = event.kind,
        timeSpan = event.timeSpan,
        tier = event.tier,
        vei = refs.flatMap(_.vei).maxOption.map(Event.CatalogueRef.Vei.rawOf),
        magnitude = refs.flatMap(_.magnitude).maxOption.map(Event.CatalogueRef.Magnitude.rawOf),
        findingsNear = Event.Lead.FindingsNear.counted(nearby(event, shape, km, years).size),
        km = km,
        years = years,
        proposed = Event.Lead.Candidates.counted(candidates.count(_.status == Event.Candidate.Status.Proposed)),
        attesting = Event.Lead.Candidates.counted(candidates.count(_.status == Event.Candidate.Status.Confirmed))
      )

    def corrections(
        status: Option[Event.Correction.Status],
        event: Option[Event.Id],
        limit: Limit,
        offset: Offset
    )(using grant: Granted.CatalogueRead): Either[Problems, Event.Correction.Page] = {
      val rows = orderedCorrections(
        catalogue.corrections
          .filter(c => c.targetKind == Event.Correction.TargetKind.Event)
          .filter(c => event.forall(e => c.targetId == Event.Correction.TargetId.of(e)))
          .filter(c => status.fold(c.status != Event.Correction.Status.Agreed)(s => c.status == s))
      )
      val total = rows.size
      val from = Offset.rawOf(offset).max(0)
      val page = rows.drop(from).take(Limit.rawOf(limit).max(1))
      Right(Event.Correction.Page(Event.Correction.Page.Total.counted(total), page))
    }

    def catalogues(installed: Vector[Event.CatalogueInfo])(using
        grant: Granted.CatalogueRead
    ): Either[Problems, Vector[Event.CatalogueListing]] =
      val refs = catalogue.catalogueRefs.values.flatten.toVector
      val providers = (refs.map(_.provider) ++ catalogue.importParts.keys).distinct
        .sortBy(Event.Catalogue.rawOf)(using Ordering.String)
      val stored = providers.map(provider =>
        provider -> Event.CatalogueListing.Records.counted(refs.count(_.provider == provider).toLong)
      )
      Right(Event.CatalogueListing.of(installed = installed, configured = catalogues, stored = stored))

    def leads(
        query: Event.Query,
        km: Tolerance.Km,
        years: Tolerance.Years,
        limit: Limit,
        offset: Offset
    )(using grant: Granted.CatalogueRead): Either[Problems, Event.Lead.Page] =
      prepared(query).map { rows =>
        val facts = rows.map((event, shape) => leadFacts(event, shape, km, years)).filter(_.eligible)
        val sorted = facts.sortBy(f =>
          (
            Event.Tier.rawOf(f.tier) != Event.Tier.rawOf(Event.Tier.Catalogue),
            -(f.vei.getOrElse(0) + f.magnitude.getOrElse(0.0)),
            f.timeSpan.startOrder,
            Event.Id.rawOf(f.eventId)
          )
        )
        val total = sorted.size
        val from = Offset.rawOf(offset).max(0)
        val page = sorted.drop(from).take(Limit.rawOf(limit).max(1)).flatMap(EventLeads.of)
        Event.Lead.Page(Event.Lead.Page.Total.counted(total), page)
      }

    def nearby(
        asked: Event.Lead.Nearby.Asked,
        settings: Event.Lead.Nearby.Settings
    ): Either[Problems, Vector[Event.Lead.Nearby]] =
      val keys = asked.citekeys.toSet
      val radius = Tolerance.Km.rawOf(settings.km)
      val points = catalogue.eventFindings.flatMap(finding =>
        for
          point <- finding.point
          first <- finding.period.start
          last <- finding.period.end
          if keys.contains(finding.citekey) && Event.Lead.Nearby.Period
            .overlaps(period = asked.period, first = first, last = last)
        yield point
      )
      val found = Vector.newBuilder[Event.Lead.Nearby]
      val rows = events.iterator
      var problems: Option[Problems] = None
      while points.nonEmpty && rows.hasNext && problems.isEmpty do
        val event = rows.next()
        val refs = catalogue.catalogueRefs.getOrElse(event.id, Vector.empty)
        val vei = refs.flatMap(_.vei).maxOption
        val magnitude = refs.flatMap(_.magnitude).maxOption
        val dated =
          event.timeSpan.outer.exists((start, end) =>
            Event.Lead.Nearby.Period.overlaps(period = asked.period, first = start, last = end)
          )
        event.catalogue.filter(_ => dated && Event.Lead.Nearby.large(event.kind, vei, magnitude, settings)).foreach {
          provider =>
            shapeOf(event) match
              case Left(failed) => problems = Some(failed)
              case Right(shape) =>
                shape.flatMap(_.anchor).foreach { anchor =>
                  val near = points
                    .count(point => Event.FindingRef.Km.rawOf(Geodesy.distance(from = anchor, to = point)) <= radius)
                  if near > 0 then
                    found += Event.Lead.Nearby.of(
                      Event.Lead.Nearby.Found(
                        id = event.id,
                        label = event.label,
                        kind = event.kind,
                        names = event.names,
                        timeSpan = event.timeSpan,
                        vei = vei,
                        magnitude = magnitude,
                        near = Event.Lead.FindingsNear.counted(near),
                        provider = provider
                      ),
                      catalogues
                    )
                }
        }
      problems.toLeft(Event.Lead.Nearby.chosen(found.result(), asked.text, settings))

    private def current(s: CatalogueState, id: Event.Id): Event.Id =
      s.eventAliases.get(Event.Id.rawOf(id)).getOrElse(id)

    private def missingIn(s: CatalogueState, references: Vector[Event.Link]): Vector[Event.Link] =
      references.filter {
        case Event.Link.ToPlace(id) => !s.places.contains(id)
        case Event.Link.ToEvent(id) => !s.events.contains(id)
      }

    private def entryAfter(written: Either[Problems, Event.Id]): Either[Problems, Event.Entry] =
      written.flatMap(id =>
        entryOf(id).flatMap {
          case Some(entry) => Right(entry)
          case None        => Left(NonEmptyVector.one(Event.Problem.Missing(id)))
        }
      )

    private def toEvent(s: CatalogueState, id: Event.Id, in: Event.Put, creator: Creator): Event =
      val previous = s.events.get(id)
      val sameSpan = previous.exists(_.timeSpan == in.timeSpan)
      Event(
        id = id,
        label = in.label,
        kind = in.kind,
        timeSpan = in.timeSpan,
        historicity = in.historicity,
        placeId = in.placeId,
        parentId = in.parentId,
        description = in.description,
        citekey = in.citekey,
        scale = in.scale.getOrElse(Event.Scale.Local),
        scaleStated = if in.scale.isDefined then Event.ScaleStated.Stated else Event.ScaleStated.Inferred,
        tier = Event.Tier.Catalogue,
        precision = Event.Precision.Undated,
        central = if sameSpan then previous.flatMap(_.central) else None,
        plusMinus = if sameSpan then previous.flatMap(_.plusMinus) else None,
        datingMethod = if sameSpan then previous.flatMap(_.datingMethod) else None,
        names = previous.map(_.names).getOrElse(Vector.empty),
        catalogue = previous.flatMap(_.catalogue),
        wikidata = previous.flatMap(_.wikidata),
        geometry = in.geometry,
        creator = previous.flatMap(_.creator).orElse(Some(creator)),
        createdAt = previous.flatMap(_.createdAt).orElse(Some(EventService.createdAt(clock)))
      )

    private def patched(event: Event, p: Event.Patch): Event =
      val spanMoved = p.timeSpan.isDefined
      event
        .modify(_.label)
        .setTo(p.label.getOrElse(event.label))
        .modify(_.kind)
        .setTo(p.kind.getOrElse(event.kind))
        .modify(_.timeSpan)
        .setTo(p.timeSpan.getOrElse(event.timeSpan))
        .modify(_.central)
        .setTo(if spanMoved then None else event.central)
        .modify(_.plusMinus)
        .setTo(if spanMoved then None else event.plusMinus)
        .modify(_.datingMethod)
        .setTo(if spanMoved then None else event.datingMethod)
        .modify(_.historicity)
        .setTo(p.historicity.getOrElse(event.historicity))
        .modify(_.geometry)
        .setTo(p.geometry.fold(event.geometry)(Event.Patch.Change.kept))
        .modify(_.placeId)
        .setTo(p.placeId.orElse(event.placeId))
        .modify(_.parentId)
        .setTo(p.parentId.orElse(event.parentId))
        .modify(_.description)
        .setTo(p.description.fold(event.description)(Event.Patch.Change.kept))
        .modify(_.citekey)
        .setTo(p.citekey.orElse(event.citekey))
        .modify(_.scale)
        .setTo(p.scale.flatMap(Event.Patch.Change.kept).getOrElse(event.scale))
        .modify(_.scaleStated)
        .setTo(p.scale match
          case Some(Event.Patch.Change.Set(_)) => Event.ScaleStated.Stated
          case Some(Event.Patch.Change.Clear)  => Event.ScaleStated.Inferred
          case None                            => event.scaleStated)
        .modify(_.wikidata)
        .setTo(p.wikidata.fold(event.wikidata)(Event.Patch.Change.kept))

    private def corrected(
        s: CatalogueState,
        id: Event.Id,
        stated: Vector[Event.Correction.Value]
    ): Either[Problems, CatalogueState] =
      EventService.upstreamIn(s, id) match
        case None         => Right(s)
        case Some(record) =>
          Event.Correction
            .written(
              stated = stated,
              upstream = Event.Correction.Value.upstreamOf(record, geometry),
              codec = geometry
            )
            .map(writes =>
              EventService.correctionsWritten(
                s,
                id,
                writes,
                record.provider,
                EventService.correctedAt(clock),
                Bundle.Time.now(clock)
              )
            )

    def put(id: Event.Id, in: Event.Put)(using
        creator: Creator
    )(using
        grant: Granted.CatalogueWrite
    ): Either[Problems, Event.Entry] =
      state.joined {
        val kept = in.lastOfEach
        val uid = ids.next[Record]()
        entryAfter(
          EventService
            .checkedGeometry(kept.geometry, geometry)
            .flatMap(_ =>
              CatalogueState.changed(state) { s =>
                val to = current(s, id)
                for
                  _ <- EventService.unknown(missingIn(s, kept.references.filterNot(_ == Event.Link.ToEvent(to))))
                  placed = s
                    .modify(_.events)
                    .using(_.updated(to, toEvent(s, to, kept, creator)))
                    .modify(_.eventUids)
                    .using(uids => if uids.contains(to) then uids else uids.updated(to, uid))
                    .modify(_.eventMarks)
                    .using(marks =>
                      exchange.fold(marks)(site =>
                        marks.updated(
                          to,
                          marks
                            .get(to)
                            .fold(Carried.Mark(uid, site.origin, Bundle.Time.now(site.clock), creator))(site.touched)
                        )
                      )
                    )
                    .modify(_.eventDatings)
                    .using(_.filterNot(_.eventId == to) ++ kept.datings.map(_.modify(_.eventId).setTo(to)))
                    .modify(_.eventEdges)
                    .using(_.filterNot(e => e.srcId == to || e.dstId == to) ++ kept.edges)
                    .modify(_.eventParticipants)
                    .using(_.filterNot(_.eventId == to) ++ kept.participants.map(_.modify(_.eventId).setTo(to)))
                  after <- corrected(EventService.settled(placed, to), to, kept.stated)
                yield (after, to)
              }
            )
        )
      }

    def patch(id: Event.Id, p: Event.Patch)(using
        creator: Creator
    )(using
        grant: Granted.CatalogueWrite
    ): Either[Problems, Event.Entry] =
      state.joined {
        entryAfter(
          EventService
            .checkedPatch(p, geometry)
            .flatMap(_ =>
              CatalogueState.changed(state) { s =>
                val to = current(s, id)
                for
                  event <- s.events.get(to).toRight(NonEmptyVector.one(Event.Problem.Missing(to)))
                  _ <- EventService.unknown(missingIn(s, p.references.filterNot(_ == Event.Link.ToEvent(to))))
                  placed = s
                    .modify(_.events)
                    .using(_.updated(to, patched(event, p)))
                    .modify(_.eventMarks)
                    .using(marks =>
                      marks.get(to).fold(marks)(mark => marks.updated(to, exchange.fold(mark)(_.touched(mark))))
                    )
                    .modify(_.eventDatings)
                    .using(rows =>
                      p.datings.fold(rows)(asked =>
                        rows.filterNot(_.eventId == to) ++ asked.map(_.modify(_.eventId).setTo(to))
                      )
                    )
                    .modify(_.eventEdges)
                    .using(rows =>
                      p.edges.fold(rows)(asked => rows.filterNot(e => e.srcId == to || e.dstId == to) ++ asked)
                    )
                    .modify(_.eventParticipants)
                    .using(rows =>
                      p.participants
                        .fold(rows)(asked =>
                          rows.filterNot(_.eventId == to) ++ asked.map(_.modify(_.eventId).setTo(to))
                        )
                    )
                  after <- corrected(EventService.settled(placed, to), to, p.stated)
                yield (after, to)
              }
            )
        )
      }

    private def renamed(fromId: Event.Id, to: Event.Id)(s: CatalogueState): CatalogueState =
      EventService.renamed(
        s,
        fromId = fromId,
        to = to,
        mark => exchange.fold(mark)(_.touched(mark)),
        exchange.map(site => Bundle.Time.now(site.clock))
      )

    def rename(from: Event.Id, to: Event.Id)(using
        creator: Creator
    )(using
        grant: Granted.CatalogueWrite
    ): Either[Problems, Event.Renamed] =
      state.joined {
        CatalogueState.changed(state) { s =>
          val moved = current(s, from)
          if !s.events.contains(moved) then Left(NonEmptyVector.one(Event.Problem.Missing(moved)))
          else if s.events.contains(to) then Left(NonEmptyVector.one(Event.Problem.AlreadyExists(to)))
          else
            s.eventAliases.get(Event.Id.rawOf(to)).filter(_ != moved) match
              case Some(other) => Left(NonEmptyVector.one(Event.Problem.Aliased(id = to, current = other)))
              case None        => Right((renamed(fromId = moved, to = to)(s), Event.Renamed(from = moved, to = to)))
        }
      }

    def delete(id: Event.Id)(using creator: Creator)(using grant: Granted.CatalogueWrite): Either[Problems, Event.Id] =
      state.joined {
        CatalogueState
          .changed(state) { s =>
            val to = current(s, id)
            if s.events.contains(to) then Right((EventService.deleted(s, to), to -> s.eventMarks.get(to)))
            else Left(NonEmptyVector.one(Event.Problem.Missing(to)))
          }
          .flatMap { (to, mark) =>
            exchange
              .zip(mark)
              .zip(identities)
              .fold[Either[Problems, Unit]](Right(())) { case ((site, gone), buried) =>
                buried.bury(site.buried(gone, Kind.Event))
              }
              .map(_ => to)
          }
      }

    def known(ids: Set[Event.Id], uids: Set[EntityId[Record]])(using
        grant: Granted.CatalogueRead
    ): Either[Problems, Map[Event.Id, Event.Labelled]] = {
      val s = catalogue
      val asked = ids ++ ids.flatMap(id => s.eventAliases.get(Event.Id.rawOf(id)))
      Right(
        s.events.collect {
          case (id, event) if asked.contains(id) || s.eventUids.get(id).exists(uids.contains) =>
            id -> Event.Labelled(event.label, s.eventUids.get(id))
        }
      )
    }

    def aliasMap(using grant: Granted.CatalogueRead): Either[Problems, Map[Event.Id, Event.Id]] =
      Right(catalogue.eventAliases.map((alias, current) => Event.Id.lifted(alias) -> current))

    def correctionConflicts(using grant: Granted.CatalogueRead): Either[Problems, Vector[Event.Correction]] =
      Right(
        Event.Correction.conflictOrder(
          catalogue.corrections.filter(_.targetKind == Event.Correction.TargetKind.Event)
        )
      )
