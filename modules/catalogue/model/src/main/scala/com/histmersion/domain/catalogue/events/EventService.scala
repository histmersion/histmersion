package com.histmersion
package domain.catalogue.events

import domain.catalogue.evidence.Attestation
import domain.catalogue.places.{CatalogueState, Place}
import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, Transactor, WriteTx}
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import kernel.Newtype
import util.nonempty.NonEmptyVector

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import hearth.kindlings.jsoniterjson.{Json, JsonObject}
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import java.util.Locale
import java.util.concurrent.atomic.AtomicReference
import scala.util.Try

trait EventService:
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
  def catalogues(using Granted.CatalogueRead): Either[Problems, Vector[Event.CatalogueInfo]]
  def leads(
      query: Event.Query,
      km: EventService.Tolerance.Km,
      years: EventService.Tolerance.Years,
      limit: EventService.Limit,
      offset: EventService.Offset
  )(using Granted.CatalogueRead): Either[Problems, Event.Lead.Page]
  def put(id: Event.Id, in: Event.Put)(using Creator)(using Granted.CatalogueWrite): Either[Problems, Event.Entry]
  def patch(id: Event.Id, p: Event.Patch)(using Creator)(using Granted.CatalogueWrite): Either[Problems, Event.Entry]
  def rename(from: Event.Id, to: Event.Id)(using Granted.CatalogueWrite): Either[Problems, (Event.Id, Event.Id)]
  def delete(id: Event.Id)(using Granted.CatalogueWrite): Either[Problems, Boolean]
  def knownLabels(ids: Set[Event.Id]): Either[Problems, Map[Event.Id, Event.Label]]
  def aliasMap: Either[Problems, Map[String, Event.Id]]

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
    def renamedTo(id: Event.Id)(using ReadTx): Either[Problems, Option[Event.Id]]
    def exists(id: Event.Id)(using ReadTx): Either[Problems, Boolean]
    def put(id: Event.Id, in: Event.Put)(using WriteTx, Creator): Either[Problems, Unit]
    def patch(id: Event.Id, p: Event.Patch)(using WriteTx, Creator): Either[Problems, Unit]
    def rename(from: Event.Id, to: Event.Id)(using WriteTx): Either[Problems, Unit]
    def delete(id: Event.Id)(using WriteTx): Either[Problems, Boolean]
    def upstreamOf(id: Event.Id)(using ReadTx): Either[Problems, Option[(Event.Correction.Upstream, String)]]
    def recordCorrection(
        targetId: Event.Id,
        field: Event.Correction.Field,
        value: Event.Correction.Value,
        upstreamValue: Event.Correction.UpstreamValue,
        upstream: Event.Correction.Upstream
    )(using WriteTx, Creator): Either[Problems, Unit]
    def dropCorrection(targetId: Event.Id, field: Event.Correction.Field)(using
        WriteTx
    ): Either[Problems, Unit]
    def labelsOf(ids: Set[Event.Id])(using ReadTx): Either[Problems, Map[Event.Id, Event.Label]]
    def aliases(using ReadTx): Either[Problems, Map[String, Event.Id]]

  def apply(
      transactor: Transactor,
      repository: Repository,
      sources: Event.Query.SourceFilter,
      catalogues: Vector[Event.CatalogueInfo],
      geometry: Event.Geometry.Codec
  ): EventService =
    Implementation(
      transactor = transactor,
      repository = repository,
      sources = sources,
      catalogues = catalogues,
      geometry = geometry
    )

  private[catalogue] def upstreamFields(recordJson: String): Map[String, String] =
    val parsed = Try(readFromString[Json](recordJson)(using jsonValueCodec)).toOption
    val obj = parsed.flatMap(_.asObject).getOrElse(JsonObject.empty)
    def str(field: String): Option[String] = obj(field).flatMap(_.asString)
    def jsonOf(field: String): String = str(field).map(v => Event.jsonString(v)).getOrElse("null")
    Map(
      "label" -> jsonOf("label"),
      "kind" -> jsonOf("kind"),
      "description" -> jsonOf("description"),
      "historicity" -> jsonOf("historicity"),
      "citekey" -> jsonOf("citekey"),
      "placeId" -> jsonOf("placeId"),
      "parentId" -> jsonOf("parentId"),
      "scale" -> jsonOf("scale"),
      "wikidata" -> jsonOf("wikidata"),
      "timeSpan" ->
        obj("timeSpan")
          .flatMap(_.asObject)
          .map(ts =>
            def year(f: String): String = ts(f).flatMap(_.asNumber).map(_.toString).getOrElse("null")
            s"""{"notBefore":${year("notBefore")},"beginBy":${year("beginBy")},""" +
              s""""endFrom":${year("endFrom")},"notAfter":${year("notAfter")}}"""
          )
          .getOrElse("null")
    )

  final private class Implementation(
      transactor: Transactor,
      repository: Repository,
      sources: Event.Query.SourceFilter,
      catalogues: Vector[Event.CatalogueInfo],
      geometry: Event.Geometry.Codec
  ) extends EventService:
    private def checkedGeometry(in: Option[Event.Geometry]): Either[Problems, Unit] =
      in match
        case None           => Right(())
        case Some(document) =>
          if Event.Geometry.rawOf(document).trim.isEmpty then Right(())
          else
            geometry.parse(document) match
              case Right(_)       => Right(())
              case Left(problems) => Left(problems.map(_ => Event.Problem.MalformedGeometry))
    def list(query: Event.Query)(using grant: Granted.CatalogueRead): Either[Problems, Event.Page] =
      transactor.read(repository.list(query.normalized, sources))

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

    def catalogues(using grant: Granted.CatalogueRead): Either[Problems, Vector[Event.CatalogueInfo]] =
      Right(catalogues)

    def leads(
        query: Event.Query,
        km: Tolerance.Km,
        years: Tolerance.Years,
        limit: Limit,
        offset: Offset
    )(using grant: Granted.CatalogueRead): Either[Problems, Event.Lead.Page] =
      transactor.read(repository.leads(query.normalized, sources, km, years, limit, offset))

    private def current(id: Event.Id): Event.Id =
      transactor.read(repository.renamedTo(id)).toOption.flatten.getOrElse(id)

    private def recordCorrections(
        id: Event.Id,
        fields: Vector[(Event.Correction.Field, Event.Correction.Value)]
    )(using WriteTx, Creator): Either[Problems, Unit] =
      repository.upstreamOf(id).flatMap {
        case None                         => Right(())
        case Some((upstream, recordJson)) =>
          val upstreamFields = EventService.upstreamFields(recordJson)
          fields.foldLeft(Right(()): Either[Problems, Unit]) { (acc, pair) =>
            val (field, value) = pair
            val upstreamValue = Event.Correction.UpstreamValue.lifted(
              upstreamFields.getOrElse(Event.Correction.Field.rawOf(field), "null")
            )
            acc.flatMap { _ =>
              if Event.Correction.Value.rawOf(value) == Event.Correction.UpstreamValue.rawOf(upstreamValue) then
                repository.dropCorrection(id, field)
              else repository.recordCorrection(id, field, value, upstreamValue, upstream)
            }
          }
      }

    def put(id: Event.Id, in: Event.Put)(using
        creator: Creator
    )(using
        grant: Granted.CatalogueWrite
    ): Either[Problems, Event.Entry] =
      val to = current(id)
      checkedGeometry(in.geometry).flatMap { _ =>
        transactor
          .write(repository.put(to, in).flatMap(_ => recordCorrections(to, Event.Patch.fieldsOfPut(in))))
          .flatMap(_ => entryOf(to))
          .flatMap {
            case Some(entry) => Right(entry)
            case None        => Left(NonEmptyVector.one(Event.Problem.Missing(to)))
          }
      }

    def patch(id: Event.Id, p: Event.Patch)(using
        creator: Creator
    )(using
        grant: Granted.CatalogueWrite
    ): Either[Problems, Event.Entry] =
      val to = current(id)
      checkedGeometry(p.geometry).flatMap { _ =>
        transactor
          .write(
            repository.exists(to).flatMap { found =>
              if !found then Left(NonEmptyVector.one(Event.Problem.Missing(to)))
              else repository.patch(to, p).flatMap(_ => recordCorrections(to, p.fields))
            }
          )
          .flatMap(_ => entryOf(to))
          .flatMap {
            case Some(entry) => Right(entry)
            case None        => Left(NonEmptyVector.one(Event.Problem.Missing(to)))
          }
      }

    def rename(from: Event.Id, to: Event.Id)(using
        grant: Granted.CatalogueWrite
    ): Either[Problems, (Event.Id, Event.Id)] =
      val currentId = current(from)
      transactor.write(repository.rename(currentId, to)).map(_ => (currentId, to))

    def delete(id: Event.Id)(using grant: Granted.CatalogueWrite): Either[Problems, Boolean] =
      val to = current(id)
      transactor.write(repository.delete(to)).flatMap { had =>
        if had then Right(true) else Left(NonEmptyVector.one(Event.Problem.Missing(to)))
      }

    def knownLabels(ids: Set[Event.Id]): Either[Problems, Map[Event.Id, Event.Label]] =
      transactor.read(repository.labelsOf(ids))

    def aliasMap: Either[Problems, Map[String, Event.Id]] =
      transactor.read(repository.aliases)

  final class InMemory(
      state: AtomicReference[CatalogueState],
      geometry: Event.Geometry.Codec,
      proximity: Proximity,
      catalogues: Vector[Event.CatalogueInfo] = Vector.empty,
      sources: Event.Query => Option[Vector[Event.Citekey]] = _ => None,
      source: Event.Citekey => Option[(Option[Event.SourceRef.Title], Option[Year])] = _ => None
  ) extends EventService:
    private def catalogue: CatalogueState = state.get()

    private def events: Vector[Event] = catalogue.events.values.toVector

    private def selected(query: Event.Query): Vector[Event] = {
      val keys = sources(query)
      val filter = query.filter
      events.filter { event =>
        val inPeriod = (filter.from, filter.to) match
          case (None, None) => true
          case _            =>
            val from = filter.from.getOrElse(Year(-5000000L))
            val to = filter.to.getOrElse(Year(1000000L))
            event.timeSpan.outer.forall((a, b) => a.rawValue <= to.rawValue && b.rawValue >= from.rawValue)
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

    private def geometryOf(event: Event): Option[Event.Geometry] =
      event.geometry.orElse(
        event.placeId.flatMap(id =>
          catalogue.places.get(id).flatMap(_.geometry).map(value => Event.Geometry.lifted(Place.Geometry.rawOf(value)))
        )
      )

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
      geometryOf(event) match
        case Some(document) => geometry.parse(document).map(Some(_))
        case None           => Right(None)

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
        document.foreach { value =>
          geometry.outline(value, tolerance) match
            case Left(found)    => problems = Some(found)
            case Right(outline) =>
              val _ = result += ((event.id, outline))
        }
      problems.toLeft(result.result())

    private def nearby(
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
        finding <- catalogue.eventFindings
        point <- finding.point.toVector
        first <- finding.period.start.toVector
        last <- finding.period.end.toVector
        if first.rawValue <= end.rawValue + margin && last.rawValue >= start.rawValue - margin
        dy = radius / 111.32
        dx = dy / math.cos(math.toRadians(Place.Lat.rawOf(anchor.lat))).max(0.05)
        if math.abs(Place.Lat.rawOf(point.lat) - Place.Lat.rawOf(anchor.lat)) <= dy &&
          math.abs(Place.Lon.rawOf(point.lon) - Place.Lon.rawOf(anchor.lon)) <= dx
        distance = Geodesy.distance(anchor, point)
        if Event.FindingRef.Km.rawOf(distance) <= radius
      yield Event.FindingRef(
        id = finding.id,
        citekey = finding.citekey,
        claim = finding.claim,
        km = distance,
        yearGap = Event.FindingRef.YearGap.lifted(
          math.max(0L, math.max(first.rawValue - end.rawValue, start.rawValue - last.rawValue))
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

    private[catalogue] def nearFindingsOf(
        id: Event.Id,
        km: Tolerance.Km,
        years: Tolerance.Years,
        limit: Limit
    ): Vector[Event.FindingRef] =
      val current = catalogue.eventAliases.get(Event.Id.rawOf(id)).getOrElse(id)
      catalogue.events
        .get(current)
        .toVector
        .flatMap { event =>
          shapeOf(event).toOption.flatten.toVector.flatMap(shape => nearby(event, Some(shape), km, years))
        }
        .take(Limit.rawOf(limit).max(1))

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
    ): Either[Problems, Event.Geo.List] = prepared(query).flatMap { rows =>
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
              anchor = Event.Geo.Anchor.lifted(if event.geometry.isDefined then "event" else "place"),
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
                    Event.Correction.TargetKind.rawOf(c.targetKind) == "event" &&
                      Event.Correction.TargetId.rawOf(c.targetId) == Event.Id.rawOf(current)
                  )
                  .sortBy(c => (c.field, c.id)),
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
      rows.sortBy(c => (c.status != Event.Correction.Status.Conflict, c.targetId, c.field, c.id))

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
          .filter(c => Event.Correction.TargetKind.rawOf(c.targetKind) == "event")
          .filter(c => event.forall(e => Event.Correction.TargetId.rawOf(c.targetId) == Event.Id.rawOf(e)))
          .filter(c => status.fold(c.status != Event.Correction.Status.Agreed)(s => c.status == s))
      )
      val total = rows.size
      val from = Offset.rawOf(offset).max(0)
      val page = rows.drop(from).take(Limit.rawOf(limit).max(1))
      Right(Event.Correction.Page(Event.Correction.Page.Total.counted(total), page))
    }

    def catalogues(using grant: Granted.CatalogueRead): Either[Problems, Vector[Event.CatalogueInfo]] =
      Right(catalogues)

    def leads(
        query: Event.Query,
        km: Tolerance.Km,
        years: Tolerance.Years,
        limit: Limit,
        offset: Offset
    )(using grant: Granted.CatalogueRead): Either[Problems, Event.Lead.Page] = prepared(query).map { rows =>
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

    private def scaleOf(in: Event.Put, hasParent: Boolean): Event.Scale =
      EventScale.effective(
        stated = in.scale,
        kind = in.kind,
        hasParent = EventScale.HasParent.lifted(hasParent),
        placeKind = in.placeId.flatMap(id => catalogue.places.get(id)).map(_.kind),
        geometryType = in.geometry.map(g => Event.Geometry.rawOf(g))
      )

    private def toEvent(id: Event.Id, in: Event.Put, previous: Option[Event], creator: Option[Creator]): Event =
      val sameSpan = previous.exists(_.timeSpan == in.timeSpan)
      val central = if sameSpan then previous.flatMap(_.central) else None
      val plusMinus = if sameSpan then previous.flatMap(_.plusMinus) else None
      val datingMethod = if sameSpan then previous.flatMap(_.datingMethod) else None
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
        scale = scaleOf(in, hasParent = in.parentId.isDefined),
        scaleStated = if in.scale.isDefined then Event.ScaleStated.Stated else Event.ScaleStated.Inferred,
        tier = if in.citekey.isDefined then Event.Tier.Attested else Event.Tier.Catalogue,
        precision = EventPrecision.of(EventPrecision.uncertainty(in.timeSpan, plusMinus)),
        central = central,
        plusMinus = plusMinus,
        datingMethod = datingMethod,
        names = previous.map(_.names).getOrElse(Vector.empty),
        catalogue = previous.flatMap(_.catalogue),
        wikidata = previous.flatMap(_.wikidata),
        geometry = in.geometry,
        creator = previous.flatMap(_.creator).orElse(creator),
        createdAt = previous.flatMap(_.createdAt)
      )

    private def applyPatch(event: Event, p: Event.Patch): Event =
      val kind = p.kind.getOrElse(event.kind)
      val placeId = p.placeId.orElse(event.placeId)
      val parentId = p.parentId.orElse(event.parentId)
      val geometry = p.geometry match
        case Some(g) if Event.Geometry.rawOf(g).trim.isEmpty => None
        case Some(g)                                         => Some(g)
        case None                                            => event.geometry
      val scale = p.scale match
        case Some(s) =>
          EventScale.effective(
            stated = Some(s),
            kind = kind,
            hasParent = EventScale.HasParent.lifted(parentId.isDefined),
            placeKind = placeId.flatMap(id => catalogue.places.get(id)).map(_.kind),
            geometryType = geometry.map(g => Event.Geometry.rawOf(g))
          )
        case None => event.scale
      val spanMoved = p.timeSpan.isDefined
      val timeSpan = p.timeSpan.getOrElse(event.timeSpan)
      val plusMinus = if spanMoved then None else event.plusMinus
      event
        .modify(_.label)
        .setTo(p.label.getOrElse(event.label))
        .modify(_.kind)
        .setTo(kind)
        .modify(_.timeSpan)
        .setTo(timeSpan)
        .modify(_.central)
        .setTo(if spanMoved then None else event.central)
        .modify(_.plusMinus)
        .setTo(plusMinus)
        .modify(_.datingMethod)
        .setTo(if spanMoved then None else event.datingMethod)
        .modify(_.precision)
        .setTo(EventPrecision.of(EventPrecision.uncertainty(timeSpan, plusMinus)))
        .modify(_.historicity)
        .setTo(p.historicity.getOrElse(event.historicity))
        .modify(_.geometry)
        .setTo(geometry)
        .modify(_.placeId)
        .setTo(placeId)
        .modify(_.parentId)
        .setTo(parentId)
        .modify(_.description)
        .setTo(p.description.orElse(event.description))
        .modify(_.citekey)
        .setTo(p.citekey.orElse(event.citekey))
        .modify(_.scale)
        .setTo(scale)
        .modify(_.scaleStated)
        .setTo(if p.scale.isDefined then Event.ScaleStated.Stated else event.scaleStated)
        .modify(_.wikidata)
        .setTo(p.wikidata.orElse(event.wikidata))
        .modify(_.tier)
        .setTo(if p.citekey.isDefined || event.citekey.isDefined then Event.Tier.Attested else event.tier)

    private def recordCorrections(
        id: Event.Id,
        fields: Vector[(Event.Correction.Field, Event.Correction.Value)]
    ): Unit =
      catalogue.catalogueRecords.get(id).flatMap(_.headOption).foreach { record =>
        val upstream = Event.Correction.Upstream.lifted(Event.CatalogueRecord.Provider.rawOf(record.provider))
        val upstreamFields = EventService.upstreamFields(Event.CatalogueRecord.Raw.rawOf(record.raw))
        fields.foreach { (field, value) =>
          val upstreamValue = Event.Correction.UpstreamValue.lifted(
            upstreamFields.getOrElse(Event.Correction.Field.rawOf(field), "null")
          )
          val _ = state.updateAndGet { s =>
            val kept = s.corrections.filterNot(c =>
              Event.Correction.TargetId.rawOf(c.targetId) == Event.Id.rawOf(id) &&
                Event.Correction.Field.rawOf(c.field) == Event.Correction.Field.rawOf(field)
            )
            if Event.Correction.Value.rawOf(value) == Event.Correction.UpstreamValue.rawOf(upstreamValue) then
              s.copy(corrections = kept)
            else
              val nextId = s.corrections.map(c => Event.Correction.Id.rawOf(c.id)).maxOption.getOrElse(0L) + 1L
              s.copy(corrections =
                kept :+ Event.Correction(
                  id = Event.Correction.Id.lifted(nextId),
                  targetKind = Event.Correction.TargetKind.Event,
                  targetId = Event.Correction.TargetId.lifted(Event.Id.rawOf(id)),
                  field = field,
                  value = value,
                  upstream = Some(upstream),
                  upstreamValue = upstreamValue,
                  upstreamNow = None,
                  status = Event.Correction.Status.Active,
                  label = None,
                  createdAt = Event.Correction.CreatedAt.lifted(""),
                  checkedAt = None
                )
              )
          }
        }
      }

    private def checkedGeometry(in: Option[Event.Geometry]): Either[Problems, Unit] =
      in match
        case None           => Right(())
        case Some(document) =>
          if Event.Geometry.rawOf(document).trim.isEmpty then Right(())
          else
            geometry.parse(document) match
              case Right(_)       => Right(())
              case Left(problems) => Left(problems.map(_ => Event.Problem.MalformedGeometry))

    def put(id: Event.Id, in: Event.Put)(using
        creator: Creator
    )(using
        grant: Granted.CatalogueWrite
    ): Either[Problems, Event.Entry] =
      val to = catalogue.eventAliases.get(Event.Id.rawOf(id)).getOrElse(id)
      checkedGeometry(in.geometry).flatMap { _ =>
        val _ = state.updateAndGet { s =>
          val event = toEvent(to, in, s.events.get(to), Some(creator))
          s.copy(
            events = s.events.updated(to, event),
            eventDatings = s.eventDatings.filterNot(_.eventId == to) ++ in.datings.map(_.copy(eventId = to)),
            eventEdges = s.eventEdges.filterNot(e => e.srcId == to || e.dstId == to) ++ in.edges,
            eventParticipants =
              s.eventParticipants.filterNot(_.eventId == to) ++ in.participants.map(_.copy(eventId = to))
          )
        }
        recordCorrections(to, Event.Patch.fieldsOfPut(in))
        entryOf(to).flatMap {
          case Some(entry) => Right(entry)
          case None        => Left(NonEmptyVector.one(Event.Problem.Missing(to)))
        }
      }

    def patch(id: Event.Id, p: Event.Patch)(using
        creator: Creator
    )(using
        grant: Granted.CatalogueWrite
    ): Either[Problems, Event.Entry] =
      val to = catalogue.eventAliases.get(Event.Id.rawOf(id)).getOrElse(id)
      checkedGeometry(p.geometry).flatMap { _ =>
        catalogue.events.get(to) match
          case None        => Left(NonEmptyVector.one(Event.Problem.Missing(to)))
          case Some(event) =>
            val _ = state.updateAndGet { s =>
              s.copy(
                events = s.events.updated(to, applyPatch(event, p)),
                eventDatings = p.datings match
                  case Some(ds) => s.eventDatings.filterNot(_.eventId == to) ++ ds.map(_.copy(eventId = to))
                  case None     => s.eventDatings,
                eventEdges = p.edges match
                  case Some(es) => s.eventEdges.filterNot(e => e.srcId == to || e.dstId == to) ++ es
                  case None     => s.eventEdges,
                eventParticipants = p.participants match
                  case Some(ps) => s.eventParticipants.filterNot(_.eventId == to) ++ ps.map(_.copy(eventId = to))
                  case None     => s.eventParticipants
              )
            }
            recordCorrections(to, p.fields)
            entryOf(to).flatMap {
              case Some(entry) => Right(entry)
              case None        => Left(NonEmptyVector.one(Event.Problem.Missing(to)))
            }
      }

    private def renamed(fromId: Event.Id, to: Event.Id)(s: CatalogueState): CatalogueState =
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
            if Event.Correction.TargetKind.rawOf(c.targetKind) == "event" &&
              Event.Correction.TargetId.rawOf(c.targetId) == Event.Id.rawOf(fromId)
            then c.modify(_.targetId).setTo(Event.Correction.TargetId.lifted(Event.Id.rawOf(to)))
            else c
          )
        )
        .modify(_.catalogueRefs)
        .using(_.map((k: Event.Id, v: Vector[Event.CatalogueRef]) => ren(k) -> v))
        .modify(_.candidates)
        .using(_.map((k: Event.Id, v: Vector[Event.Candidate]) => ren(k) -> v.map(_.copy(eventId = ren(k)))))
        .modify(_.linkChecks)
        .using(_.map(ren))
        .modify(_.eventAliases)
        .setTo(
          (s.eventAliases - Event.Id.rawOf(to)).map((a, t) => a -> ren(t)) + (Event.Id.rawOf(fromId) -> to)
        )

    def rename(from: Event.Id, to: Event.Id)(using
        grant: Granted.CatalogueWrite
    ): Either[Problems, (Event.Id, Event.Id)] =
      val fromId = catalogue.eventAliases.get(Event.Id.rawOf(from)).getOrElse(from)
      if !catalogue.events.contains(fromId) then Left(NonEmptyVector.one(Event.Problem.Missing(fromId)))
      else if catalogue.events.contains(to) then Left(NonEmptyVector.one(Event.Problem.AlreadyExists(to)))
      else if catalogue.eventAliases.get(Event.Id.rawOf(to)).exists(_ != fromId) then
        Left(
          NonEmptyVector.one(
            Event.Problem.Aliased(id = to, current = catalogue.eventAliases(Event.Id.rawOf(to)))
          )
        )
      else
        val _ = state.updateAndGet(renamed(fromId, to))
        Right((fromId, to))

    def delete(id: Event.Id)(using grant: Granted.CatalogueWrite): Either[Problems, Boolean] =
      val to = catalogue.eventAliases.get(Event.Id.rawOf(id)).getOrElse(id)
      val had = catalogue.events.contains(to)
      val _ = state.updateAndGet { s =>
        s.copy(
          events = s.events - to,
          eventDatings = s.eventDatings.filterNot(_.eventId == to),
          eventEdges = s.eventEdges.filterNot(e => e.srcId == to || e.dstId == to),
          eventParticipants = s.eventParticipants.filterNot(_.eventId == to),
          corrections = s.corrections.filterNot(c =>
            Event.Correction.TargetKind.rawOf(c.targetKind) == "event" &&
              Event.Correction.TargetId.rawOf(c.targetId) == Event.Id.rawOf(to)
          ),
          catalogueRefs = s.catalogueRefs - to,
          candidates = s.candidates - to,
          linkChecks = s.linkChecks - to
        )
      }
      if had then Right(true) else Left(NonEmptyVector.one(Event.Problem.Missing(to)))

    def knownLabels(ids: Set[Event.Id]): Either[Problems, Map[Event.Id, Event.Label]] =
      Right(catalogue.events.filter((k, _) => ids.contains(k)).map((k, v) => k -> v.label))

    def aliasMap: Either[Problems, Map[String, Event.Id]] =
      Right(catalogue.eventAliases)
