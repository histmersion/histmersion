package com.histmersion
package domain.catalogue.maptiles

import domain.catalogue.events.{Event, EventLeads, EventPrecision, EventService}
import domain.catalogue.places.{CatalogueState, Place}
import domain.catalogue.places.refinement.SiteType
import domain.kernel.database.{ReadTx, Transactor, WriteTx}
import domain.kernel.grant.Granted
import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import domain.kernel.time.Year
import kernel.Newtype
import util.database.{SharedState, SharedTransactor}
import util.nonempty.NonEmptyVector
import util.runtime.Live

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import java.util.Locale

trait MapTileService:
  def tile(query: MapTileService.Query)(using Granted.CatalogueRead): Either[Problems, MapTileService.Answer]
  def rebuild(using Granted.CatalogueWrite): Either[Problems, Unit]

object MapTileService:
  enum Layer derives CanEqual:
    case Sites, Events, Media

    private[catalogue] def wire: String = this match
      case Sites  => "sites"
      case Events => "events"
      case Media  => "media"

    private[catalogue] def groups: Vector[Group] = this match
      case Sites  => Vector(Group.Places, Group.Corpus, Group.Events)
      case Events => Vector(Group.Events, Group.Places, Group.Corpus)
      case Media  => Vector(Group.Media)

  object Layer:
    def parse(raw: TileFeatures.Text): Either[Problem, Layer] =
      values
        .find(_.wire == TileFeatures.Text.rawOf(raw).trim.toLowerCase(Locale.ROOT))
        .toRight(Problem.UnknownLayer(raw))

  enum Group derives CanEqual:
    case Places, Corpus, Events, Media, Undated
    private[catalogue] def wire: String = toString.toLowerCase(Locale.ROOT)

  enum Undated derives CanEqual:
    case Include, Exclude

  enum Status derives CanEqual:
    case Ok, NotModified

  enum Availability derives CanEqual:
    case Present, Missing

  final case class Requested(events: Event.Query, context: Option[Event.Query.Context])

  final case class Query(
      layer: Layer,
      zoom: TileCoord.Zoom,
      column: TileCoord.Column,
      row: TileCoord.Row,
      events: Event.Query = Event.Query(),
      siteType: Option[TileFeatures.Text] = None,
      provider: Option[TileFeatures.Text] = None,
      license: Option[TileFeatures.Text] = None,
      undated: Undated = Undated.Exclude,
      ifNoneMatch: Option[Etag] = None,
      requested: Option[Requested] = None
  ):
    private[catalogue] def key(c: TileCoord, versions: Map[Group, Version]): CacheKey =
      val original =
        requested.getOrElse(Requested(events, Option.when(events.context == Event.Query.Context.On)(events.context)))
      val asked = original.events
      val filter = asked.filter
      val period = (filter.from, filter.to) match
        case (None, None) => ""
        case (lo, hi)     =>
          s"${lo.fold("-1000000000")(_.rawValue.toString)}..${hi.fold("1000000000")(_.rawValue.toString)}"
      val flag = if undated == Undated.Include then "undated" else ""
      def option[A](value: Option[A])(text: A => String): String = value.fold("")(text)
      val parameters = layer match
        case Layer.Sites  => Vector(period, option(siteType)(TileFeatures.Text.rawOf), flag)
        case Layer.Events =>
          val span = if period.isEmpty then "None" else s"Some(Period(${period.replace("..", ",")}))"
          val q = filter.q.fold("None")(v => s"Some(${Event.Query.Filter.Q.rawOf(v)})")
          val tags = filter.tags.map(Event.Query.Filter.Tags.rawOf).mkString("List(", ", ", ")")
          val places = filter.places.map(Event.Query.Filter.Places.rawOf).mkString("List(", ", ", ")")
          val title = filter.title.fold("None")(v => s"Some(${Event.Query.Filter.Title.rawOf(v)})")
          val authors = filter.authors.map(Event.Query.Filter.Author.rawOf).mkString("List(", ", ", ")")
          val topics = filter.topics.map(Event.Query.Filter.Topic.rawOf).mkString("List(", ", ", ")")
          val statuses = filter.statuses.map(Event.Query.Filter.Status.rawOf).mkString("List(", ", ", ")")
          val years = filter.published match
            case Event.Query.Filter.Published(None, None) => "None"
            case Event.Query.Filter.Published(from, to)   =>
              s"Some(${from.fold("")(_.rawValue.toString)},${to.fold("")(_.rawValue.toString)})"
          val box = filter.box.fold("None")(area =>
            Vector(Place.Lon.rawOf(area.minLon), Place.Lat.rawOf(area.minLat), Place.Lon.rawOf(area.maxLon))
              .appended(Place.Lat.rawOf(area.maxLat))
              .mkString("Some(", ",", ")")
          )
          val goal = filter.goal.fold("None")(v => s"Some(${Event.Query.Filter.Goal.rawOf(v)})")
          val legacy =
            s"Filter($q,$tags,$authors,$places,$topics,$statuses,$years,$span,$box,Relevance,0,0,$title,$goal)"
          Vector(
            legacy,
            option(asked.kind)(Event.Query.Kind.rawOf),
            option(asked.tier)(Event.Query.Tier.rawOf),
            option(asked.historicity)(Event.Query.Historicity.rawOf),
            original.context.fold("")(value => if value == Event.Query.Context.On then "true" else "false"),
            option(asked.text)(Event.Query.Text.rawOf),
            option(asked.placeId)(Place.Id.rawOf),
            flag
          )
        case Layer.Media =>
          Vector(
            period,
            option(asked.kind)(Event.Query.Kind.rawOf),
            option(provider)(TileFeatures.Text.rawOf),
            option(license)(TileFeatures.Text.rawOf)
          )
      CacheKey.lifted(
        (Vector(
          layer.wire,
          s"${TileCoord.Zoom.rawOf(c.z)}/${TileCoord.Column.rawOf(c.x)}/${TileCoord.Row.rawOf(c.y)}"
        ) ++ parameters ++
          layer.groups.map(g => s"${g.wire}=${Version.rawOf(versions.getOrElse(g, Version(0L)))}")).mkString("|")
      )

  final case class Answer(bytes: Vector[Byte], etag: Etag, status: Status)
  final case class Settings(grid: TileGrid, cacheBytes: CacheBytes, keptZoom: TileCoord.Zoom, modernFrom: Year)

  type CacheKey = CacheKey.T
  object CacheKey extends Newtype[String, Pure]:
    private[catalogue] def lifted(raw: String): CacheKey = carry(raw)
    private[catalogue] def rawOf(value: CacheKey): String = unwrap(value)

  type Etag = Etag.T
  object Etag extends Newtype[String, Pure]:
    private[catalogue] def lifted(raw: String): Etag = carry(raw)
    private[catalogue] def rawOf(value: Etag): String = unwrap(value)
    private[catalogue] def matches(header: Option[Etag], tag: Etag): Boolean =
      header.exists(value =>
        unwrap(value).split(",").exists { token =>
          val held = token.trim.stripPrefix("W/")
          held == "*" || held == unwrap(tag)
        }
      )

  type Version = Version.T
  object Version extends Newtype[Long, Pure]:
    private[catalogue] def lifted(raw: Long): Version = carry(raw)
    private[catalogue] def rawOf(value: Version): Long = unwrap(value)

  type CacheBytes = CacheBytes.T
  object CacheBytes extends Newtype[Long, Pure]:
    private[catalogue] def lifted(raw: Long): CacheBytes = carry(raw)
    private[catalogue] def rawOf(value: CacheBytes): Long = unwrap(value)

  private[catalogue] def versionsAfter(before: CatalogueState, after: CatalogueState): Map[Group, Version] =
    val places =
      !(before.places eq after.places) || !(before.types eq after.types) || !(before.overrides eq after.overrides)
    val events =
      !(before.events eq after.events) || !(before.attestations eq after.attestations) || !(before.catalogueRefs eq after.catalogueRefs)
    val corpus = !(before.placements eq after.placements) || !(before.eventFindings eq after.eventFindings)
    val undated = places && (before.places.valuesIterator ++ after.places.valuesIterator).exists(p =>
      p.period.start.isEmpty && p.period.end.isEmpty
    )
    Vector(Group.Places -> places, Group.Events -> events, Group.Corpus -> corpus, Group.Undated -> undated)
      .foldLeft(before.mapVersions) { case (versions, (group, moved)) =>
        if moved then versions.updated(group, Version.lifted(Version.rawOf(versions.getOrElse(group, Version(0L))) + 1))
        else versions
      }

  trait Repository:
    def cache: TileCache
    def availability(layer: Layer): Availability
    def versions(using ReadTx): Either[Problems, Map[Group, Version]]
    def served(layer: Layer, versions: Map[Group, Version])(using ReadTx): Either[Problems, Map[Group, Version]]
    def cut(query: Query, coordinate: TileCoord, settings: Settings)(using ReadTx): Either[Problems, TileFeatures]
    def rebuild(settings: Settings)(using WriteTx): Either[Problems, Unit]

  def apply(
      transactor: Transactor & SharedTransactor,
      repository: Repository,
      writer: VectorTileWriter,
      settings: Live[Settings]
  ): MapTileService =
    Implementation(transactor, repository, writer, settings, repository.cache)

  private def answer(
      query: Query,
      versions: Map[Group, Version],
      coordinate: TileCoord,
      settings: Settings,
      writer: VectorTileWriter,
      cache: TileCache
  )(cut: => Either[Problems, TileFeatures]): Either[Problems, Answer] =
    val key = query.key(coordinate, versions)
    val tag = writer.etag(key)
    if query.events.filter.goal.nonEmpty then
      cut.flatMap(writer.encode(query.layer, _)).map { bytes =>
        val drawn = writer.etag(CacheKey.lifted(s"${CacheKey.rawOf(key)}|${bytes.hashCode}"))
        if Etag.matches(query.ifNoneMatch, drawn) then Answer(Vector.empty, drawn, Status.NotModified)
        else Answer(bytes, drawn, Status.Ok)
      }
    else if Etag.matches(query.ifNoneMatch, tag) then Right(Answer(Vector.empty, tag, Status.NotModified))
    else
      cache.get(key) match
        case Some(bytes) => Right(Answer(bytes, tag, Status.Ok))
        case None        =>
          cut.flatMap(writer.encode(query.layer, _)).map { bytes =>
            cache.put(key, bytes, settings.cacheBytes)
            Answer(bytes, tag, Status.Ok)
          }

  final private class Implementation(
      transactor: Transactor & SharedTransactor,
      repository: Repository,
      writer: VectorTileWriter,
      settings: Live[Settings],
      cache: TileCache
  ) extends MapTileService:
    def tile(query: Query)(using Granted.CatalogueRead): Either[Problems, Answer] = transactor.readOnly {
      val current = settings.current
      for
        c <- TileCoord
          .of(z = query.zoom, x = query.column, y = query.row, maximum = current.grid.maximum)
          .left
          .map(NonEmptyVector.one)
        _ <- Either.cond(
          repository.availability(query.layer) == Availability.Present,
          (),
          NonEmptyVector.one(Problem.LayerUnavailable(query.layer))
        )
        stored <- transactor.read(repository.versions)
        versions <- transactor.read(repository.served(query.layer, stored))
        result <- answer(query, versions, c, current, writer, cache)(transactor.read(repository.cut(query, c, current)))
      yield result
    }

    def rebuild(using Granted.CatalogueWrite): Either[Problems, Unit] =
      transactor.write(repository.rebuild(settings.current))

  final class InMemory(
      state: SharedState[CatalogueState],
      writer: VectorTileWriter,
      settings: Live[Settings],
      events: EventService,
      geometry: Event.Geometry.Codec,
      places: SiteType.Decoder & Place.Properties.Modern.Decoder,
      media: Option[MapLayer] = None
  ) extends MapTileService:
    private val cache = TileCache()

    def tile(query: Query)(using Granted.CatalogueRead): Either[Problems, Answer] = state.readOnly {
      val current = settings.current
      val kept = state.get()
      for
        c <- TileCoord
          .of(z = query.zoom, x = query.column, y = query.row, maximum = current.grid.maximum)
          .left
          .map(NonEmptyVector.one)
        _ <- Either.cond(
          query.layer != Layer.Media || media.nonEmpty,
          (),
          NonEmptyVector.one(Problem.LayerUnavailable(query.layer))
        )
        versions = media
          .flatMap(_.generation)
          .fold(kept.mapVersions)(version => kept.mapVersions.updated(Group.Media, version))
        result <- answer(query, versions, c, current, writer, cache)(
          if query.layer == Layer.Media then
            media
              .toRight(NonEmptyVector.one(Problem.LayerUnavailable(query.layer)))
              .flatMap(_.cut(query, c, current.grid))
          else candidates(kept, query, current).map(TileCell.cells(c, current.grid, _))
        )
      yield result
    }

    private def candidates(kept: CatalogueState, query: Query, settings: Settings)(using
        Granted.CatalogueRead
    ): Either[Problems, Vector[TileCell.Candidate]] =
      query.layer match
        case Layer.Media  => Left(NonEmptyVector.one(Problem.LayerUnavailable(query.layer)))
        case Layer.Events =>
          val datedQuery =
            query.events.modify(_.filter.limit).setTo(Some(Event.Query.Filter.Limit.lifted(Int.MaxValue)))
          val allQuery = datedQuery.modify(_.filter.from).setTo(None).modify(_.filter.to).setTo(None)
          for
            dated <- events.list(datedQuery)
            all <-
              if query.undated == Undated.Include then
                events.list(allQuery).map(_.events.filter(_.timeSpan.outer.isEmpty))
              else Right(Vector.empty)
            candidates <- eventCandidates(kept, dated.events.filter(e => EventPrecision.mapped(e.precision)) ++ all)
          yield candidates
        case Layer.Sites =>
          val found = Vector.newBuilder[TileCell.Candidate]
          var errors: Option[Problems] = None
          kept.places.values.toVector
            .sortBy(_.id)
            .map { place =>
              kept.overrides.find(_.placeId == place.id).fold(place) { overrideRow =>
                place
                  .modify(_.kind)
                  .setTo(overrideRow.kind.getOrElse(place.kind))
                  .modify(_.period)
                  .setTo(overrideRow.period.getOrElse(place.period))
                  .modify(_.geometry)
                  .setTo(overrideRow.point.orElse(place.geometry))
              }
            }
            .filter(p => Place.Kind.rawOf(p.kind) == "site")
            .foreach { p =>
              p.geometry.foreach { document =>
                geometry.parse(Event.Geometry.lift.carried(document)) match
                  case Left(problems) => errors = Some(problems)
                  case Right(shape)   =>
                    shape.anchor.foreach { point =>
                      val undated = p.period.start.isEmpty && p.period.end.isEmpty
                      val byEvents = kept.events.values.toVector
                        .filter(_.placeId.contains(p.id))
                        .flatMap(_.timeSpan.outer)
                        .map((lo, hi) => SiteWindow.Span.of(Place.Period(start = Some(lo), end = Some(hi))))
                      val byFindings = kept.eventFindings
                        .filter(f =>
                          kept.placements.contains(Event.FindingRef.Id.rawOf(f.id) -> p.id) &&
                            (f.period.start.isDefined || f.period.end.isDefined)
                        )
                        .map(f => SiteWindow.Span.of(f.period))
                      val modern = places.modern(p.properties)
                      val isModern = modern == Place.Properties.Modern.Present
                      val evidence = byEvents ++ byFindings
                      val imported =
                        p.importSource.exists(s => Set("wikidata", "geonames", "tgn")(Place.ImportSource.rawOf(s)))
                      val shown = !(imported && undated) && SiteWindow(
                        from = query.events.filter.from.map(SiteWindow.Edge.lift.carried(_)),
                        to = query.events.filter.to.map(SiteWindow.Edge.lift.carried(_)),
                        modernFrom = SiteWindow.Edge.lift.carried(settings.modernFrom)
                      ).includes(SiteWindow.Span.of(p.period), modern, evidence)
                      val window = Place.Period(start = query.events.filter.from, end = query.events.filter.to)
                      val attested = evidence.exists(_.meets(SiteWindow.Span.of(window)))
                      val informative =
                        !Place.Label.rawOf(p.label).matches("(?i)^\\s*(untitled|unnamed(\\s+\\w+)?)\\s*$")
                      val siteType = places.of(p).map(kind => SiteType.Kind.Wire.rawOf(kind.wire))
                      val typed = query.siteType
                        .map(t => TileFeatures.Text.rawOf(t).trim.toLowerCase(Locale.ROOT))
                        .filter(_.nonEmpty)
                        .forall(siteType.contains)
                      if informative && typed && (shown || (undated && query.undated == Undated.Include))
                      then
                        found += TileCell.site(
                          p,
                          point,
                          siteType,
                          if undated && (!attested || imported || isModern) then Undated.Include else Undated.Exclude,
                          modern
                        )
                    }
              }
            }
          errors.toLeft(found.result())

    private def eventCandidates(
        kept: CatalogueState,
        selected: Vector[Event]
    ): Either[Problems, Vector[TileCell.Candidate]] =
      selected.foldLeft[Either[Problems, Vector[TileCell.Candidate]]](Right(Vector.empty)) { (found, event) =>
        for
          before <- found
          shape <- EventService.shapeIn(kept, event, geometry)
        yield before ++ shape.flatMap(_.anchor).map { point =>
          val refs = kept.catalogueRefs.getOrElse(event.id, Vector.empty)
          TileCell.event(
            Event.Geo(
              event = event,
              lat = point.lat,
              lon = point.lon,
              anchor =
                if event.geometry.isDefined then Event.Geo.Anchor.OwnGeometry else Event.Geo.Anchor.PlaceGeometry,
              placeLabel = event.placeId.flatMap(id => kept.places.get(id).map(_.label)),
              outline = None,
              size = EventLeads.size(
                refs.flatMap(_.vei).map(Event.CatalogueRef.Vei.rawOf).maxOption,
                refs.flatMap(_.magnitude).map(Event.CatalogueRef.Magnitude.rawOf).maxOption
              ),
              dating = EventPrecision.note(event.central, event.plusMinus, event.datingMethod)
            )
          )
        }
      }

    def rebuild(using Granted.CatalogueWrite): Either[Problems, Unit] =
      state.joined {
        Right(())
      }

  enum Problem extends KernelProblem derives CanEqual:
    case UnknownLayer(raw: TileFeatures.Text)
    case ZoomWithin(zoom: TileCoord.Zoom, maximum: TileCoord.Zoom)
    case TileWithin(column: TileCoord.Column, row: TileCoord.Row, zoom: TileCoord.Zoom)
    case LayerUnavailable(layer: Layer)
    case InvalidCoordinate
    case UnknownGroup(raw: TileFeatures.Text)

    def outcome: Outcome = this match
      case LayerUnavailable(_)                                                          => Outcome.NotFound
      case UnknownGroup(_)                                                              => Outcome.Fault
      case UnknownLayer(_) | ZoomWithin(_, _) | TileWithin(_, _, _) | InvalidCoordinate => Outcome.Usage
