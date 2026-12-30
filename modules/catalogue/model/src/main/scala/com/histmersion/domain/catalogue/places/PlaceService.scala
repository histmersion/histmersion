package com.histmersion
package domain.catalogue.places

import domain.catalogue.events.Event
import domain.catalogue.gazetteer.{GazetteerService, Geocode}
import domain.catalogue.maptiles.MapTileService
import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, Transactor, WriteTx}
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import kernel.Newtype
import util.data.diagnostics.Figure
import util.data.exchange.{Bundle, Carried, Kind}
import util.database.SharedState
import util.identity.IdentityExchange
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import java.util.Locale

trait PlaceService:
  def counted: Either[Problems, Figure.Count]
  def search(asked: Place.Search)(using Granted.CatalogueRead): Either[Problems, Vector[Place.Hit]]
  def get(id: Place.Id, asOf: Option[Year])(using Granted.CatalogueRead): Either[Problems, Place.Entry]
  def counts(id: Place.Id)(using Granted.CatalogueRead): Either[Problems, Place.Entry.Counts]
  def children(id: Place.Id, asOf: Option[Year])(using Granted.CatalogueRead): Either[Problems, Vector[Place.Summary]]
  def tree(id: Place.Id, asOf: Option[Year], depth: Option[PlaceService.DepthLimit])(using
      Granted.CatalogueRead
  ): Either[Problems, Vector[Place.TreeRow]]
  def footprints(id: Place.Id, asOf: Option[Year])(using
      Granted.CatalogueRead
  ): Either[Problems, Vector[Place.Footprint]]
  def links(id: Place.Id)(using Granted.CatalogueRead): Either[Problems, Vector[Place.Link]]
  def manualNames(id: Option[Place.Id])(using Granted.CatalogueRead): Either[Problems, Vector[ManualName]]
  def overrides(id: Option[Place.Id])(using Granted.CatalogueRead): Either[Problems, Vector[OverrideView]]
  def geo(asked: Place.Geo)(using Granted.CatalogueRead): Either[Problems, PlaceService.GeoJson]
  def add(in: Place.Add)(using Creator)(using Granted.CatalogueWrite): Either[Problems, Place.Summary]
  def addName(id: Place.Id, name: Place.Name.Value, lang: Option[Place.Name.Lang])(using
      Granted.CatalogueWrite
  ): Either[Problems, Place.NameChanged]
  def removeName(id: Place.Id, name: Place.Name.Value, lang: Option[Place.Name.Lang])(using
      Granted.CatalogueWrite
  ): Either[Problems, Place.NameChanged]
  def setOverride(id: Place.Id, edit: Place.OverrideEdit)(using
      Creator
  )(using
      Granted.CatalogueWrite
  ): Either[Problems, Place.OverrideChanged] =
    Place.OverrideEdit.refusal(edit) match
      case Some(problem) => Left(NonEmptyVector.one(problem))
      case None          => setOverrideStored(id, edit)

  def setOverrideStored(id: Place.Id, edit: Place.OverrideEdit)(using
      Creator
  )(using
      Granted.CatalogueWrite
  ): Either[Problems, Place.OverrideChanged]
  def merge(from: Place.Id, into: Place.Id)(using
      Granted.CatalogueWrite
  ): Either[Problems, Place.Gone]
  def remove(id: Place.Id, reason: Option[Place.Override.Reason])(using
      Granted.CatalogueWrite
  ): Either[Problems, Place.Gone]
  def rename(from: Place.Id, to: Place.Id)(using Granted.CatalogueWrite): Either[Problems, Place.Renamed]

object PlaceService:
  final case class Site(modernFrom: Year, candidates: Place.Search.Candidates)

  private[catalogue] def placeKey(text: String): String =
    val withoutAside = text.replaceAll("\\([^)]*\\)", " ")
    val folded = withoutAside.toLowerCase(Locale.ROOT).map(c => if c.isLetterOrDigit then c else ' ')
    val spaced = folded.mkString.replaceAll(" {2,}", " ").trim
    if spaced.startsWith("the ") then spaced.drop(4) else spaced

  private[catalogue] def jsonString(text: String): String =
    val out = StringBuilder(text.length + 2)
    val _ = out.append('"')
    text.foreach {
      case '"'          => out.append("\\\"")
      case '\\'         => out.append("\\\\")
      case '\n'         => out.append("\\n")
      case '\r'         => out.append("\\r")
      case '\t'         => out.append("\\t")
      case '\b'         => out.append("\\b")
      case '\f'         => out.append("\\f")
      case c if c < ' ' => out.append(f"\\u${c.toInt}%04x")
      case c            => out.append(c)
    }
    out.append('"').toString

  private[catalogue] def periodOption(period: Place.Period): Option[Place.Period] =
    if period.start.isEmpty && period.end.isEmpty then None else Some(period)

  private[catalogue] def pointGeometry(point: Place.Point): Place.Geometry =
    Place.Geometry.lifted(
      s"""{"type":"Point","coordinates":[${Place.Lon.rawOf(point.lon)},${Place.Lat.rawOf(point.lat)}]}"""
    )

  type DepthLimit = DepthLimit.T
  object DepthLimit extends Newtype[Int, Pure]:
    private[catalogue] def lifted(raw: Int): DepthLimit = carry(raw)
    private[catalogue] def rawOf(value: DepthLimit.T): Int = unwrap(value)

  type GeoJson = GeoJson.T
  object GeoJson extends Newtype[String, Pure]:
    private[catalogue] def lifted(raw: String): GeoJson = carry(raw)
    private[catalogue] def rawOf(value: GeoJson.T): String = unwrap(value)

  trait Repository:
    def counted(using ReadTx): Either[Problems, Figure.Count]
    def search(asked: Place.Search, modernFrom: Year, candidates: Place.Search.Candidates)(using
        ReadTx
    ): Either[Problems, Vector[Place.Hit]]
    def get(id: Place.Id, asOf: Option[Year], modernFrom: Year)(using
        ReadTx
    ): Either[Problems, Option[Place.Entry]]
    def counts(id: Place.Id)(using ReadTx): Either[Problems, Place.Entry.Counts]
    def children(id: Place.Id, asOf: Option[Year], modernFrom: Year)(using
        ReadTx
    ): Either[Problems, Vector[Place.Summary]]
    def tree(id: Place.Id, asOf: Option[Year], depth: Option[DepthLimit], modernFrom: Year)(using
        ReadTx
    ): Either[Problems, Vector[Place.TreeRow]]
    def footprints(id: Place.Id, asOf: Option[Year])(using ReadTx): Either[Problems, Vector[Place.Footprint]]
    def links(id: Place.Id)(using ReadTx): Either[Problems, Vector[Place.Link]]
    def manualNames(id: Option[Place.Id])(using ReadTx): Either[Problems, Vector[ManualName]]
    def overrides(id: Option[Place.Id])(using ReadTx): Either[Problems, Vector[OverrideView]]
    def geo(asked: Place.Geo, modernFrom: Year)(using ReadTx): Either[Problems, GeoJson]
    def aliasOf(id: Place.Id)(using ReadTx): Option[Place.Id]
    def labelOf(id: Place.Id)(using ReadTx): Option[Place.Label]
    def linkedFindings(id: Place.Id)(using ReadTx): Either[Problems, Vector[String]]
    def summaryOf(id: Place.Id)(using ReadTx): Either[Problems, Option[Place.Summary]]
    def addPlace(in: Place.Add)(using WriteTx)(using Creator): Either[Problems, Place.Summary]
    def addName(id: Place.Id, name: Place.Name.Value, lang: Option[Place.Name.Lang])(using
        WriteTx
    ): Either[Problems, Place.NameChanged]
    def removeName(id: Place.Id, name: Place.Name.Value, lang: Option[Place.Name.Lang])(using
        WriteTx
    ): Either[Problems, Place.NameChanged]
    def setOverride(id: Place.Id, edit: Place.OverrideEdit)(using
        WriteTx
    )(using
        Creator
    ): Either[Problems, Place.OverrideChanged]
    def merge(from: Place.Id, into: Place.Id)(using WriteTx): Either[Problems, Place.Gone]
    def remove(
        id: Place.Id,
        reason: Option[Place.Override.Reason],
        referred: Vector[(Referrer.Label, Place.Problem.Reference)]
    )(using
        WriteTx
    ): Either[Problems, Place.Gone]
    def rename(from: Place.Id, to: Place.Id)(using WriteTx): Either[Problems, Unit]

  def apply(
      transactor: Transactor,
      repository: Repository,
      site: Site,
      referrers: Referrers = Referrers.none
  ): PlaceService =
    Implementation(transactor = transactor, repository = repository, site = site, referrers = referrers)

  final private class Implementation(
      transactor: Transactor,
      repository: Repository,
      site: Site,
      referrers: Referrers
  ) extends PlaceService:
    private def resolved(id: Place.Id)(using ReadTx): Place.Id = repository.aliasOf(id).getOrElse(id)

    def counted: Either[Problems, Figure.Count] = transactor.read(repository.counted)

    def search(asked: Place.Search)(using grant: Granted.CatalogueRead): Either[Problems, Vector[Place.Hit]] =
      transactor.read(repository.search(asked, site.modernFrom, site.candidates))

    def get(id: Place.Id, asOf: Option[Year])(using grant: Granted.CatalogueRead): Either[Problems, Place.Entry] =
      transactor.read {
        repository.get(resolved(id), asOf, site.modernFrom).flatMap {
          case Some(entry) => Right(entry)
          case None        => Left(NonEmptyVector.one(Place.Problem.Missing(id)))
        }
      }

    def counts(id: Place.Id)(using grant: Granted.CatalogueRead): Either[Problems, Place.Entry.Counts] =
      transactor.read(repository.counts(resolved(id)))

    def children(id: Place.Id, asOf: Option[Year])(using
        grant: Granted.CatalogueRead
    ): Either[Problems, Vector[Place.Summary]] =
      transactor.read(repository.children(resolved(id), asOf, site.modernFrom))

    def tree(id: Place.Id, asOf: Option[Year], depth: Option[DepthLimit])(using
        grant: Granted.CatalogueRead
    ): Either[Problems, Vector[Place.TreeRow]] =
      transactor.read(repository.tree(resolved(id), asOf, depth, site.modernFrom))

    def footprints(id: Place.Id, asOf: Option[Year])(using
        grant: Granted.CatalogueRead
    ): Either[Problems, Vector[Place.Footprint]] =
      transactor.read(repository.footprints(resolved(id), asOf))

    def links(id: Place.Id)(using grant: Granted.CatalogueRead): Either[Problems, Vector[Place.Link]] =
      transactor.read(repository.links(resolved(id)))

    def manualNames(id: Option[Place.Id])(using
        grant: Granted.CatalogueRead
    ): Either[Problems, Vector[ManualName]] =
      transactor.read(repository.manualNames(id.map(asked => resolved(asked))))

    def overrides(id: Option[Place.Id])(using
        grant: Granted.CatalogueRead
    ): Either[Problems, Vector[OverrideView]] =
      transactor.read(repository.overrides(id.map(asked => resolved(asked))))

    def geo(asked: Place.Geo)(using grant: Granted.CatalogueRead): Either[Problems, GeoJson] =
      transactor.read(repository.geo(asked, site.modernFrom))

    def add(in: Place.Add)(using
        creator: Creator
    )(using grant: Granted.CatalogueWrite): Either[Problems, Place.Summary] =
      transactor.write(repository.addPlace(in))

    def addName(id: Place.Id, name: Place.Name.Value, lang: Option[Place.Name.Lang])(using
        grant: Granted.CatalogueWrite
    ): Either[Problems, Place.NameChanged] =
      transactor.write(repository.addName(resolved(id), name, lang))

    def removeName(id: Place.Id, name: Place.Name.Value, lang: Option[Place.Name.Lang])(using
        grant: Granted.CatalogueWrite
    ): Either[Problems, Place.NameChanged] =
      transactor.write(repository.removeName(resolved(id), name, lang))

    def setOverrideStored(id: Place.Id, edit: Place.OverrideEdit)(using
        creator: Creator
    )(using
        grant: Granted.CatalogueWrite
    ): Either[Problems, Place.OverrideChanged] =
      transactor.write(repository.setOverride(resolved(id), edit))

    def merge(from: Place.Id, into: Place.Id)(using
        grant: Granted.CatalogueWrite
    ): Either[Problems, Place.Gone] =
      transactor.write {
        val merged: Either[Problems, Vector[Referrer.Label]] = referrers.merged(resolved(from), resolved(into))
        val gone: Either[Problems, Place.Gone] = repository.merge(resolved(from), resolved(into))
        merged.flatMap(_ => gone)
      }

    def remove(id: Place.Id, reason: Option[Place.Override.Reason])(using
        grant: Granted.CatalogueWrite
    ): Either[Problems, Place.Gone] =
      transactor.write {
        for
          external <- referrers.references(resolved(id))
          gone <- repository.remove(resolved(id), reason, external)
        yield gone
      }

    def rename(from: Place.Id, to: Place.Id)(using grant: Granted.CatalogueWrite): Either[Problems, Place.Renamed] =
      transactor.write {
        for
          rewritten <- referrers.renamed(resolved(from), to = to)
          _ <- repository.rename(resolved(from), to = to)
        yield Place.Renamed(
          entity = Place.Renamed.Entity.lifted("place"),
          from = from,
          to = to,
          rewritten = rewritten.map(w => Place.Renamed.Rewritten.lifted(Referrer.Label.rawOf(w)))
        )
      }

  final class InMemory(
      state: SharedState[CatalogueState],
      geometry: Event.Geometry.Codec,
      tolerance: GazetteerService.ToleranceKm,
      referrers: Referrers = Referrers.none,
      exchange: Option[Carried.Site] = None,
      candidates: Place.Search.Candidates,
      identities: Option[IdentityExchange] = None
  ) extends PlaceService:
    private def current: CatalogueState = state.get()

    private def buried(gone: Place, mark: Option[Carried.Mark]): Either[Problems, Unit] =
      given Creator = Creator.unrecorded
      exchange
        .zip(mark.filter(_ => gone.dataset.contains(Place.Dataset("local"))))
        .zip(identities)
        .fold[Either[Problems, Unit]](Right(())) { case ((site, kept), identity) =>
          identity.bury(site.buried(kept, Kind.Place))
        }

    def counted: Either[Problems, Figure.Count] = Right(Figure.Count.size(current.places))

    private def changed(step: CatalogueState -> CatalogueState): CatalogueState =
      state.updateAndGet { before =>
        val after = step(before)
        val marked = after
          .modify(_.placeMarks)
          .using(marks =>
            exchange.fold(marks)(site =>
              marks.filter((id, _) => after.places.contains(id)).map { (id, mark) =>
                val edited = before.places.get(id) != after.places.get(id) ||
                  before.names.filter(_.placeId == id) != after.names.filter(_.placeId == id) ||
                  before.relations.filter(_.childId == id) != after.relations.filter(_.childId == id) ||
                  before.links.filter(_.placeId == id) != after.links.filter(_.placeId == id) ||
                  before.types.filter(_.placeId == id) != after.types.filter(_.placeId == id) ||
                  before.overrides.filter(_.placeId == id) != after.overrides.filter(_.placeId == id)
                id -> (if edited && before.placeMarks.contains(id) then site.touched(mark) else mark)
              }
            )
          )
          .modify(_.eventMarks)
          .using(marks =>
            exchange.fold(marks)(site =>
              marks.map { (id, mark) =>
                val moved = before.events.get(id).flatMap(_.placeId) != after.events.get(id).flatMap(_.placeId)
                id -> (if moved then site.touched(mark) else mark)
              }
            )
          )
        marked.modify(_.mapVersions).setTo(MapTileService.versionsAfter(before = before, after = marked))
      }

    private def findingsOf(id: Place.Id): Int = current.placements.count((_, placed) => placed == id)

    private def linkedFindings(id: Place.Id): Vector[String] =
      current.placements.iterator.filter((_, placed) => placed == id).map(_._1).toVector.sorted

    private def geometryOf(place: Place): Option[Place.Geometry] =
      current.overrides.find(_.placeId == place.id).flatMap(_.point).orElse(place.geometry)

    private def isPoint(geometry: Place.Geometry): Boolean =
      Place.Geometry.rawOf(geometry).contains("\"type\":\"Point\"")

    private def idOf(place: Place): String = Place.Id.rawOf(place.id)
    private def labelOf(place: Place): String = Place.Label.rawOf(place.label)
    private def kindOf(kind: Place.Kind): String = Place.Kind.rawOf(kind)
    private def nameOf(name: Place.Name.Value): String = Place.Name.Value.rawOf(name)

    private def visible(place: Place, asOf: Option[Year]): Boolean =
      asOf.forall(place.period.contains)

    private def namesOf(id: Place.Id, asOf: Option[Year]): Vector[Place.Name] =
      current.names.filter(n => n.placeId == id && asOf.forall(n.period.contains))

    private def namesText(id: Place.Id, asOf: Option[Year]): String =
      namesOf(id, asOf).map(n => nameOf(n.name)).distinct.sorted.mkString(", ")

    private def datingOf(period: Place.Period): Place.Summary.Dating =
      if period.start.isEmpty && period.end.isEmpty then Place.Summary.Dating.Unknown
      else if period.start.isEmpty then Place.Summary.Dating.EndOnly
      else Place.Summary.Dating.Stated

    private def contestedOf(over: Option[Place.Override]): Place.Contested =
      if over.exists(_.kind.isDefined) then Place.Contested.Contested else Place.Contested.Settled

    private def summaryOf(place: Place, asOf: Option[Year]): Place.Summary =
      val over = current.overrides.find(_.placeId == place.id)
      val kind = over.flatMap(_.kind).getOrElse(place.kind)
      val period = over.flatMap(_.period).getOrElse(place.period)
      Place.Summary(
        id = place.id,
        label = place.label,
        kind = kind,
        periodStart = period.start,
        periodEnd = period.end,
        source = place.source,
        names = Place.Summary.Names.lifted(namesText(place.id, asOf)),
        contested = contestedOf(over),
        dating = datingOf(period),
        importSource = place.importSource
      )

    private def keyed(text: String, place: Place, asOf: Option[Year]): Boolean =
      val key = Geocode.key(text)
      Geocode.key(labelOf(place)) == key || namesOf(place.id, asOf).exists(n => Geocode.key(nameOf(n.name)) == key)

    private def staged(text: String, asOf: Option[Year]): Place.Search.Staged =
      val folded = Place.Search.folded(text)
      val key = Geocode.key(text)
      val names = current.names
        .filter(n => asOf.forall(n.period.contains))
        .map(n => (n, Place.Search.folded(nameOf(n.name))))
      val imported = Set("wikidata", "geonames", "tgn")
      Place.Search.Staged(
        exact = names.collect { case (n, name) if name == folded => n.placeId },
        keyed = current.places.values.toVector.filter(p => Geocode.key(labelOf(p)) == key).map(_.id),
        curated = current.places.values.toVector
          .filter(p =>
            !p.importSource.exists(source => imported(Place.ImportSource.rawOf(source))) &&
              Place.Search.folded(labelOf(p)).contains(folded)
          )
          .map(_.id),
        prefixed = names.collect { case (n, name) if name.startsWith(folded) => n.name -> n.placeId },
        contained = names.collect { case (n, name) if name.contains(folded) => n.placeId }
      )

    def search(asked: Place.Search)(using grant: Granted.CatalogueRead): Either[Problems, Vector[Place.Hit]] = {
      val text = asked.text.map(t => Place.Search.Text.rawOf(t).trim).filter(_.nonEmpty)
      val chosen = text.filter(_.length >= 3).map(t => staged(t, asked.asOf).chosen(asked.limit, candidates))
      val hits = current.places.values.toVector
        .filterNot(p => current.removals.contains(p.id))
        .filter(p => visible(p, asked.asOf))
        .filter(p =>
          text.forall(t => if t.length < 3 then keyed(t, p, asked.asOf) else chosen.exists(_.contains(p.id)))
        )
        .map { p =>
          val summary = summaryOf(p, asked.asOf)
          val matched = text.flatMap { t =>
            val folded = t.toLowerCase(Locale.ROOT)
            namesOf(p.id, asked.asOf)
              .map(n => nameOf(n.name))
              .filter(_.toLowerCase(Locale.ROOT).contains(folded))
              .sortBy(n => (n.toLowerCase(Locale.ROOT) != folded, n.length, n))
              .headOption
          }
          Place.Hit(
            summary = summary,
            matchedName = matched.map(m => Place.Hit.MatchedName.lifted(m)),
            findings = Place.Hit.Findings.lifted(findingsOf(p.id))
          )
        }
        .sortBy(h =>
          (
            text.exists(t =>
              Place.Label.rawOf(h.summary.label).toLowerCase(Locale.ROOT) == t.toLowerCase(Locale.ROOT)
            ) == false,
            text.exists(t =>
              Place.Label.rawOf(h.summary.label).toLowerCase(Locale.ROOT).startsWith(t.toLowerCase(Locale.ROOT))
            ) == false,
            Geocode.tierOf(h.summary.importSource),
            -Place.Hit.Findings.rawOf(h.findings),
            Place.Label.rawOf(h.summary.label).length,
            Place.Id.rawOf(h.summary.id)
          )
        )
      Right(asked.limit.map(l => hits.take(Place.Search.Limit.rawOf(l))).getOrElse(hits))
    }

    def get(id: Place.Id, asOf: Option[Year])(using grant: Granted.CatalogueRead): Either[Problems, Place.Entry] = {
      val resolved = resolveAlias(id)
      current.places.get(resolved) match
        case Some(place) =>
          val over = current.overrides.find(_.placeId == resolved)
          Right(
            Place.Entry(
              place = summaryOf(place, asOf),
              geometry = geometryOf(place),
              parents = parentsOf(resolved, asOf).flatMap(current.places.get).map(p => summaryOf(p, asOf)),
              children = childrenOf(resolved, asOf).flatMap(current.places.get).map(p => summaryOf(p, asOf)),
              findings = Place.Hit.Findings.lifted(findingsOf(resolved)),
              asOf = asOf,
              contested = contestedOf(over),
              footprints = footprintsOf(resolved, asOf),
              links = current.links.filter(_.placeId == resolved),
              types = current.types.filter(t => t.placeId == resolved && asOf.forall(t.period.contains)),
              counts = None,
              hasBoundary =
                if geometryOf(place).isDefined then Place.HasBoundary.Bounded else Place.HasBoundary.Unbounded,
              descriptions =
                current.descriptions.filter(d => d.placeId == resolved).sorted(using Place.Description.ordering),
              timeBasis =
                if place.period.start.isDefined then Place.Entry.TimeBasis.Dated else Place.Entry.TimeBasis.Grouping,
              locationPrecision = Place.Entry.LocationPrecision.Stated,
              siteType = place.siteType,
              record = Place.Record.empty,
              creator = None,
              createdAt = None
            )
          )
        case None => Left(NonEmptyVector.one(Place.Problem.Missing(id)))
    }

    private def parentsOf(id: Place.Id, asOf: Option[Year]): Vector[Place.Id] =
      current.relations.filter(r => r.childId == id && asOf.forall(r.period.contains)).map(_.parentId).distinct

    private def childrenOf(id: Place.Id, asOf: Option[Year]): Vector[Place.Id] =
      current.relations
        .filter(r => r.parentId == id && asOf.forall(r.period.contains))
        .map(_.childId)
        .distinct
        .filter(current.places.contains)

    def children(id: Place.Id, asOf: Option[Year])(using
        grant: Granted.CatalogueRead
    ): Either[Problems, Vector[Place.Summary]] =
      get(id, asOf).map(_.children)

    def tree(id: Place.Id, asOf: Option[Year], depth: Option[DepthLimit])(using
        grant: Granted.CatalogueRead
    ): Either[Problems, Vector[Place.TreeRow]] =
      get(id, asOf).map { _ =>
        val max = depth.map(d => DepthLimit.rawOf(d)).filter(_ > 0).getOrElse(1)
        def walk(placeId: Place.Id, at: Int): Vector[Place.TreeRow] =
          current.places.get(placeId) match
            case None        => Vector.empty
            case Some(place) =>
              val row = Place.TreeRow(
                id = place.id,
                label = place.label,
                kind = place.kind,
                depth = Place.TreeRow.Depth.lifted(at),
                findings = Place.Hit.Findings.lifted(findingsOf(place.id)),
                contested = contestedOf(current.overrides.find(_.placeId == place.id))
              )
              if at >= max then Vector(row)
              else Vector(row) ++ childrenOf(placeId, asOf).flatMap(k => walk(k, at + 1))
        walk(resolveAlias(id), 0)
      }

    def footprints(id: Place.Id, asOf: Option[Year])(using
        grant: Granted.CatalogueRead
    ): Either[Problems, Vector[Place.Footprint]] =
      Right(footprintsOf(resolveAlias(id), asOf))

    private def footprintsOf(id: Place.Id, asOf: Option[Year]): Vector[Place.Footprint] =
      current.footprints.filter(f => f.placeId == id && asOf.forall(f.period.contains))

    def links(id: Place.Id)(using grant: Granted.CatalogueRead): Either[Problems, Vector[Place.Link]] =
      Right(current.links.filter(_.placeId == resolveAlias(id)))

    def manualNames(id: Option[Place.Id])(using
        grant: Granted.CatalogueRead
    ): Either[Problems, Vector[ManualName]] = {
      val wanted = id.map(resolveAlias)
      Right(
        current.names
          .filter(n => Place.Name.Manual.rawOf(n.manual) && wanted.forall(_ == n.placeId))
          .flatMap(n => current.places.get(n.placeId).map(p => ManualName(n.placeId, p.label, n.name, n.lang)))
      )
    }

    def overrides(id: Option[Place.Id])(using
        grant: Granted.CatalogueRead
    ): Either[Problems, Vector[OverrideView]] = {
      val wanted = id.map(resolveAlias)
      Right(
        current.overrides
          .filter(o => wanted.forall(_ == o.placeId))
          .flatMap(o => current.places.get(o.placeId).map(p => view(o, p)))
      )
    }

    private def view(over: Place.Override, place: Place): OverrideView =
      OverrideView(
        placeId = place.id,
        label = place.label,
        kind = over.kind,
        period = over.period,
        periodSet = OverrideView.PeriodSet.lifted(over.period.isDefined),
        reason = over.reason,
        sourceKind = over.sourceKind,
        sourcePeriod = over.sourcePeriod,
        lat = None,
        lon = None,
        sourceLat = None,
        sourceLon = None,
        updatedAt = OverrideView.UpdatedAt.lifted("")
      )

    def counts(id: Place.Id)(using grant: Granted.CatalogueRead): Either[Problems, Place.Entry.Counts] = {
      val resolved = resolveAlias(id)
      Right(
        current.counts
          .getOrElse(
            resolved,
            Place.Entry.Counts(
              findings = Place.Hit.Findings.lifted(findingsOf(resolved)),
              events = Place.Entry.Counts.Events.lifted(0),
              articles = Place.Entry.Counts.Articles.lifted(0),
              sources = Place.Entry.Counts.Sources.lifted(0)
            )
          )
          .modify(_.findings)
          .setTo(Place.Hit.Findings.lifted(findingsOf(resolved)))
      )
    }

    private def datingText(dating: Place.Summary.Dating): String =
      dating match
        case Place.Summary.Dating.Stated  => "stated"
        case Place.Summary.Dating.EndOnly => "end-only"
        case Place.Summary.Dating.Unknown => "unknown"

    private def basisOf(place: Place): String =
      if place.period.start.isEmpty && place.period.end.isEmpty then "findings" else "dated"

    private def yearText(year: Year): String =
      Place.Geo.RawYear.rawOf(Place.Geo.RawYear.lift.carried(year)).toString

    def geo(asked: Place.Geo)(using grant: Granted.CatalogueRead): Either[Problems, GeoJson] = {
      val n = asked.limit.map(l => Place.Geo.Limit.rawOf(l)).getOrElse(Int.MaxValue).max(1)
      val within = asked.time match
        case Place.Geo.Time.Always                   => None
        case Place.Geo.Time.At(_)                    => None
        case window @ Place.Geo.Time.Within(_, _, _) => Some(window)
      val candidates = current.places.values.toVector
        .filter(p => geometryOf(p).isDefined)
        .filter(p => asked.kind.forall(k => k == p.kind))
        .filter(p =>
          asked.time match
            case Place.Geo.Time.Always          => true
            case Place.Geo.Time.At(year)        => p.period.contains(year)
            case Place.Geo.Time.Within(f, t, _) => p.period.overlaps(Place.Period(start = Some(f), end = Some(t)))
        )
      val shown =
        within match
          case None                                          => candidates
          case Some(Place.Geo.Time.Within(from, to, latest)) =>
            val latestOn = Place.Geo.Time.Latest.rawOf(latest)
            def edge(p: Place): Year =
              if latestOn then p.period.end.orElse(p.period.start).getOrElse(to)
              else p.period.start.orElse(p.period.end).getOrElse(from)
            candidates
              .groupBy(p => (kindOf(p.kind), placeKey(labelOf(p))))
              .values
              .toVector
              .flatMap { group =>
                val anchor =
                  group
                    .map(edge)
                    .reduceLeft((a, b) => if latestOn then Ordering[Year].max(a, b) else Ordering[Year].min(a, b))
                group.filter(p => edge(p) == anchor)
              }
      val features = shown.take(n).map { p =>
        val windowFields = within match
          case Some(Place.Geo.Time.Within(_, _, _)) =>
            (p.period.start.map(v => s""","periodStart":${yearText(v)}""") ++
              p.period.end.map(v => s""","periodEnd":${yearText(v)}""")).mkString
          case None => ""
        val props =
          s"""{"id":${jsonString(idOf(p))},"label":${jsonString(labelOf(p))},"kind":${jsonString(
              kindOf(p.kind)
            )},""" +
            s""""hasBoundary":${geometryOf(p).exists(g => Place.Geometry.rawOf(g).contains("\"Polygon\""))},""" +
            s""""dating":"${datingText(datingOf(p.period))}","basis":"${basisOf(p)}"""" + windowFields + "}"
        s"""{"type":"Feature","properties":$props,"geometry":${Place.Geometry.rawOf(geometryOf(p).get)}}"""
      }
      Right(GeoJson.lifted(s"""{"type":"FeatureCollection","features":[${features.mkString(",")}]}"""))
    }

    private def resolveAlias(id: Place.Id): Place.Id =
      current.aliases.getOrElse(Place.Alias.Alias.lifted(Place.Id.rawOf(id)), id)
    private def pointOf(geometry: Place.Geometry): Option[Place.Point] =
      if !isPoint(geometry) then None
      else
        """\"coordinates\":\[([-0-9.eE]+),([-0-9.eE]+)\]""".r
          .findFirstMatchIn(Place.Geometry.rawOf(geometry))
          .flatMap(m =>
            for
              lon <- Option(m.group(1))
              lat <- Option(m.group(2))
            yield Place.Point(lat = Place.Lat.lifted(lat.toDouble), lon = Place.Lon.lifted(lon.toDouble))
          )

    private def syncExtent(
        id: Place.Id,
        geom: Option[Place.Geometry],
        period: Place.Period,
        contested: Boolean,
        source: Option[Place.Source]
    ): CatalogueState => CatalogueState = { state =>
      val kept = state.footprints.filterNot(f => f.placeId == id && Place.Footprint.Role.rawOf(f.role) == "extent")
      geom match
        case None    => state.modify(_.footprints).setTo(kept)
        case Some(g) =>
          val nextId = state.footprints.map(f => Place.Footprint.Id.rawOf(f.id)).maxOption.getOrElse(0) + 1
          state
            .modify(_.footprints)
            .setTo(
              kept :+ Place.Footprint(
                id = Place.Footprint.Id.lifted(nextId),
                placeId = id,
                role = Place.Footprint.Role.lifted("extent"),
                geometry = Some(g),
                period = period,
                certainty = Some(Place.Footprint.Certainty.lifted(if contested then "uncertain" else "approximate")),
                accuracyM = None,
                citekey = source.map(s => Place.Footprint.Citekey.lifted(Place.Source.rawOf(s)))
              )
            )
    }

    private def contestedOf(place: Place): Boolean =
      place.properties.exists(p => Place.Properties.rawOf(p).contains("\"contested\":true"))

    private def nameRow(
        id: Place.Id,
        name: Place.Name.Value,
        lang: Option[Place.Name.Lang],
        manual: Boolean
    ): Place.Name =
      Place.Name(
        placeId = id,
        name = name,
        lang = lang,
        period = Place.Period(start = None, end = None),
        manual = Place.Name.Manual.lifted(raw = manual),
        importSource = Place.Name.ImportSource.lifted(""),
        importRef = Place.Name.ImportRef.lifted(""),
        importVersion = None,
        citation = None
      )

    def add(in: Place.Add)(using
        creator: Creator
    )(using grant: Granted.CatalogueWrite): Either[Problems, Place.Summary] =
      state.joined {
        val s = current
        val aliasKey = Place.Alias.Alias.lifted(Place.Id.rawOf(in.id))
        val clash: Option[Place.Problem.Clash] =
          if s.places.contains(in.id) then Some(Place.Problem.Clash.Taken)
          else if s.removals.contains(in.id) then Some(Place.Problem.Clash.Removed)
          else if s.aliases.contains(aliasKey) then
            Some(Place.Problem.Clash.OldKeyOf(owner = Place.Malformed.lifted(Place.Id.rawOf(s.aliases(aliasKey)))))
          else None
        clash match
          case Some(found) => Left(NonEmptyVector.one(Place.Problem.Claimed(in.id, found)))
          case None        =>
            val geom = pointGeometry(in.point)
            val period = in.period.getOrElse(Place.Period(start = None, end = None))
            val place = Place(
              id = in.id,
              label = in.label,
              kind = in.kind,
              geometry = Some(geom),
              period = period,
              source = Some(in.source),
              properties = Some(Place.Properties.lifted("""{"added":true}""")),
              importSource = None,
              dataset = Some(Place.Dataset("local"))
            )
            val labelName =
              nameRow(
                in.id,
                Place.Name.Value.lifted(Place.Label.rawOf(in.label)),
                None,
                manual = false
              )
            val extra = in.names.map(n => nameRow(in.id, n, in.lang, manual = false))
            val added =
              (labelName +: extra).distinctBy(n => (Place.Name.Value.rawOf(n.name).toLowerCase(Locale.ROOT), n.lang))
            val _ = changed { (st: CatalogueState) =>
              val placed = st
                .modify(_.places)
                .using(_.updated(in.id, place))
                .modify(_.placeMarks)
                .using(marks => exchange.fold(marks)(site => marks.updated(in.id, site.fresh(creator))))
                .modify(_.placePeriods)
                .using(_.updated(in.id, Some(period)))
                .modify(_.names)
                .using(_ ++ added)
              syncExtent(in.id, Some(geom), period, contestedOf(place), Some(in.source))(placed)
            }
            Right(summaryOf(place, None))
      }

    def addName(id: Place.Id, name: Place.Name.Value, lang: Option[Place.Name.Lang])(using
        grant: Granted.CatalogueWrite
    ): Either[Problems, Place.NameChanged] =
      state.joined {
        val resolved = resolveAlias(id)
        current.places.get(resolved) match
          case None        => Left(NonEmptyVector.one(Place.Problem.Missing(id)))
          case Some(place) =>
            val before =
              current.names
                .find(n =>
                  n.placeId == resolved && n.name == name && n.lang == lang && Place.Name.ImportSource
                    .rawOf(n.importSource)
                    .isEmpty
                )
                .map(n => Place.Name.Manual.rawOf(n.manual))
            if !before.contains(true) then
              val _ = changed { (st: CatalogueState) =>
                val updated =
                  if before.isDefined then
                    st.modify(_.names)
                      .using(_.map { n =>
                        if n.placeId == resolved && n.name == name && n.lang == lang && Place.Name.ImportSource
                            .rawOf(n.importSource)
                            .isEmpty
                        then n.modify(_.manual).setTo(Place.Name.Manual.lifted(raw = true))
                        else n
                      })
                  else st.modify(_.names).using(_ :+ nameRow(resolved, name, lang, manual = true))
                updated
              }
            Right(
              Place.NameChanged(
                placeId = resolved,
                label = place.label,
                name = name,
                lang = lang,
                added = Place.NameChanged.Added.Added,
                changed =
                  if before.contains(true) then Place.NameChanged.Changed.Unchanged
                  else Place.NameChanged.Changed.Changed,
                wasImported =
                  if before.contains(false) then Place.NameChanged.WasImported.Imported
                  else Place.NameChanged.WasImported.Local
              )
            )
      }

    def removeName(id: Place.Id, name: Place.Name.Value, lang: Option[Place.Name.Lang])(using
        grant: Granted.CatalogueWrite
    ): Either[Problems, Place.NameChanged] =
      state.joined {
        val resolved = resolveAlias(id)
        current.places.get(resolved) match
          case None        => Left(NonEmptyVector.one(Place.Problem.Missing(id)))
          case Some(place) =>
            val same = current.names.filter(n => n.placeId == resolved && n.name == name && n.lang == lang)
            if same.isEmpty then
              val langs = current.names
                .filter(n => n.placeId == resolved && n.name == name && Place.Name.Manual.rawOf(n.manual))
                .sortBy(n =>
                  (n.lang, Place.Name.ImportSource.rawOf(n.importSource), Place.Name.ImportRef.rawOf(n.importRef))
                )
                .map(_.lang)
              Left(NonEmptyVector.one(Place.Problem.MissingName(resolved, place.label, name, lang, langs)))
            else if !same.exists(n => Place.Name.Manual.rawOf(n.manual)) then
              Left(NonEmptyVector.one(Place.Problem.NameByHand(name, resolved, place.label)))
            else
              val _ = changed { (st: CatalogueState) =>
                st.modify(_.names)
                  .using(
                    _.filterNot(n =>
                      n.placeId == resolved && n.name == name && n.lang == lang && Place.Name.Manual.rawOf(n.manual)
                    )
                  )
              }
              Right(
                Place.NameChanged(
                  placeId = resolved,
                  label = place.label,
                  name = name,
                  lang = lang,
                  added = Place.NameChanged.Added.Kept,
                  changed = Place.NameChanged.Changed.Changed,
                  wasImported = Place.NameChanged.WasImported.Local
                )
              )
      }

    def setOverrideStored(id: Place.Id, edit: Place.OverrideEdit)(using
        creator: Creator
    )(using
        grant: Granted.CatalogueWrite
    ): Either[Problems, Place.OverrideChanged] =
      state.joined {
        val resolved = resolveAlias(id)
        current.places.get(resolved) match
          case None        => Left(NonEmptyVector.one(Place.Problem.Missing(id)))
          case Some(place) =>
            val had = current.overrides.find(_.placeId == resolved)
            val hadFindings = linkedFindings(resolved)
            edit match
              case Place.OverrideEdit.Reset =>
                had match
                  case None       => Left(NonEmptyVector.one(Place.Problem.NoOverride(resolved, place.label)))
                  case Some(over) =>
                    val _ = changed { (st: CatalogueState) =>
                      val dropped = st
                        .modify(_.overrides)
                        .using(_.filterNot(_.placeId == resolved))
                        .modify(_.overrideCreators)
                        .using(_ - resolved)
                        .modify(_.overrideCreated)
                        .using(_ - resolved)
                        .modify(_.overrideTimes)
                        .using(_ - resolved)
                      val restored = dropped
                        .modify(_.places)
                        .using(
                          _.updated(
                            resolved,
                            place
                              .modify(_.kind)
                              .setTo(over.sourceKind)
                              .modify(_.period)
                              .setTo(over.sourcePeriod)
                              .modify(_.geometry)
                              .setTo(over.sourceGeom.orElse(place.geometry))
                          )
                        )
                      val synced = syncExtent(
                        resolved,
                        over.sourceGeom.orElse(place.geometry),
                        over.sourcePeriod,
                        contestedOf(place),
                        place.source
                      )(restored)
                      FindingPlaces.materialise(synced, resolved, geometry, tolerance)
                    }
                    Right(
                      Place.OverrideChanged(
                        placeId = resolved,
                        label = place.label,
                        reset = Place.OverrideChanged.Reset.Reset,
                        kindBefore = over.kind.getOrElse(place.kind),
                        kindAfter = over.sourceKind,
                        periodBefore = periodOption(over.period.getOrElse(over.sourcePeriod)),
                        periodAfter = periodOption(over.sourcePeriod),
                        findingsBefore = Place.OverrideChanged.Count.lifted(hadFindings.size),
                        findingsAfter = Place.OverrideChanged.Count.lifted(linkedFindings(resolved).size),
                        unlocated = Place.OverrideChanged.Count
                          .lifted(hadFindings.count(f => !current.placements.exists((id, _) => id == f))),
                        latBefore = over.point.flatMap(pointOf).map(_.lat),
                        lonBefore = over.point.flatMap(pointOf).map(_.lon),
                        latAfter = place.geometry.flatMap(pointOf).map(_.lat),
                        lonAfter = place.geometry.flatMap(pointOf).map(_.lon)
                      )
                    )
              case Place.OverrideEdit.Put(kind, period, reason, point) =>
                if point.isDefined && place.geometry.exists(g => !isPoint(g)) then
                  Left(NonEmptyVector.one(Place.Problem.PointOnly(resolved, place.label)))
                else
                  val base = had.getOrElse(
                    Place.Override(
                      placeId = resolved,
                      kind = None,
                      period = None,
                      reason = None,
                      sourceKind = place.kind,
                      sourcePeriod = place.period,
                      sourceStartUnknown = Place.Override.SourceStartUnknown.lifted(raw = false),
                      point = None,
                      sourceGeom = place.geometry
                    )
                  )
                  val merged = period.map { (lo, hi) =>
                    val plo = base.period.flatMap(_.start)
                    val phi = base.period.flatMap(_.end)
                    (lo.orElse(plo), hi.orElse(phi))
                  }
                  val next = base
                    .modify(_.kind)
                    .using(k => kind.orElse(k))
                    .modify(_.period)
                    .using(p => merged.map((lo, hi) => Place.Period(start = lo, end = hi)).orElse(p))
                    .modify(_.reason)
                    .using(r => reason.orElse(r))
                    .modify(_.point)
                    .using(pt => point.map(p => pointGeometry(p)).orElse(pt))
                  val nextPeriod = next.period.getOrElse(place.period)
                  val beforePoint = geometryOf(place).flatMap(pointOf)
                  val _ = changed { (st: CatalogueState) =>
                    val replaced = st
                      .modify(_.overrides)
                      .using(os => os.filterNot(_.placeId == resolved) :+ next)
                      .modify(_.overrideCreators)
                      .using(kept => if kept.contains(resolved) then kept else kept.updated(resolved, creator))
                      .modify(_.overrideCreated)
                      .using(kept =>
                        exchange.fold(kept)(site =>
                          if kept.contains(resolved) then kept
                          else kept.updated(resolved, Bundle.Time.now(site.clock))
                        )
                      )
                      .modify(_.overrideTimes)
                      .using(kept => exchange.fold(kept)(site => kept.updated(resolved, Bundle.Time.now(site.clock))))
                    val synced = syncExtent(
                      resolved,
                      next.point.orElse(place.geometry),
                      nextPeriod,
                      contestedOf(place),
                      place.source
                    )(
                      replaced
                    )
                    FindingPlaces.materialise(synced, resolved, geometry, tolerance)
                  }
                  val afterFindings = linkedFindings(resolved)
                  val afterPoint = next.point.orElse(place.geometry).flatMap(pointOf)
                  Right(
                    Place.OverrideChanged(
                      placeId = resolved,
                      label = place.label,
                      reset = Place.OverrideChanged.Reset.Set,
                      kindBefore = had.flatMap(_.kind).getOrElse(place.kind),
                      kindAfter = next.kind.getOrElse(place.kind),
                      periodBefore = periodOption(had.flatMap(_.period).getOrElse(place.period)),
                      periodAfter = periodOption(nextPeriod),
                      findingsBefore = Place.OverrideChanged.Count.lifted(hadFindings.size),
                      findingsAfter = Place.OverrideChanged.Count.lifted(afterFindings.size),
                      unlocated = Place.OverrideChanged.Count
                        .lifted(hadFindings.count(f => !current.placements.exists((id, _) => id == f))),
                      latBefore = beforePoint.map(_.lat),
                      lonBefore = beforePoint.map(_.lon),
                      latAfter = afterPoint.map(_.lat),
                      lonAfter = afterPoint.map(_.lon)
                    )
                  )
      }

    def merge(from: Place.Id, into: Place.Id)(using grant: Granted.CatalogueWrite): Either[Problems, Place.Gone] =
      state.joined {
        val f = resolveAlias(from)
        val i = resolveAlias(into)
        given WriteTx = new WriteTx {}
        val _ = referrers.merged(from = f, into = i)
        val merging = (current.places.get(f), current.places.get(i))
        merging match
          case (None, _)   => Left(NonEmptyVector.one(Place.Problem.Missing(from)))
          case (_, None)   => Left(NonEmptyVector.one(Place.Problem.Missing(into)))
          case _ if f == i =>
            Left(
              NonEmptyVector.one(
                Place.Problem.Inconsistent(Vector(Place.Malformed.lifted("from"), Place.Malformed.lifted("into")))
              )
            )
          case (Some(fromPlace), Some(intoPlace)) =>
            val had = (linkedFindings(f) ++ linkedFindings(i)).distinct
            val fromMark = current.placeMarks.get(f)
            val _ = changed { (st: CatalogueState) =>
              st
                .modify(_.places)
                .using(_.removed(f))
                .modify(_.events)
                .using(
                  _.map((id, event) =>
                    id -> (if event.placeId.contains(f) then event.modify(_.placeId).setTo(Some(i)) else event)
                  )
                )
                .modify(_.relations)
                .using(_.map(r => if r.parentId == f && r.childId != i then r.modify(_.parentId).setTo(i) else r))
                .modify(_.links)
                .using(ls => (ls.filter(_.placeId == i) ++ ls.filter(_.placeId == f)).distinct)
                .modify(_.overrides)
                .using(_.filterNot(_.placeId == f))
                .modify(_.aliases)
                .using(as =>
                  as.map((a, t) => a -> (if t == f then i else t)) + (Place.Alias.Alias.lifted(Place.Id.rawOf(f)) -> i)
                )
                .modify(_.placeAliasTimes)
                .using(times =>
                  exchange.fold(times)(site =>
                    times.updated(Place.Alias.Alias.lift.carried(f), Bundle.Time.now(site.clock))
                  )
                )
                .modify(_.placements)
                .using(_.map((finding, placed) => finding -> (if placed == f then i else placed)))
                .modify(_.names)
                .using(_.filterNot(_.placeId == f))
                .modify(_.footprints)
                .using(_.filterNot(_.placeId == f))
                .modify(_.descriptions)
                .using(_.filterNot(_.placeId == f))
                .modify(_.types)
                .using(_.filterNot(_.placeId == f))
            }
            val after = linkedFindings(i)
            val unlocated = had.count(finding => !current.placements.exists((id, _) => id == finding))
            buried(fromPlace, fromMark).map(_ =>
              Place.Gone(
                placeId = f,
                label = fromPlace.label,
                into = Some(i),
                intoLabel = Some(intoPlace.label),
                findingsBefore = Place.Gone.Count.lifted(had.size),
                findingsAfter = Place.Gone.Count.lifted(after.size),
                unlocated = Place.Gone.Count.lifted(unlocated)
              )
            )
      }

    def remove(id: Place.Id, reason: Option[Place.Override.Reason])(using
        grant: Granted.CatalogueWrite
    ): Either[Problems, Place.Gone] =
      state.joined {
        val resolved = resolveAlias(id)
        given ReadTx = new ReadTx {}
        val referred = referrers.references(resolved).getOrElse(Vector.empty)
        current.places.get(resolved) match
          case None        => Left(NonEmptyVector.one(Place.Problem.Missing(id)))
          case Some(place) =>
            val had = linkedFindings(resolved)
            val own = Vector(
              "child-places" -> current.relations.count(r =>
                r.parentId == resolved && current.places.contains(r.childId)
              ),
              "manual-names" -> current.names.count(n => n.placeId == resolved && Place.Name.Manual.rawOf(n.manual)),
              "only-place-findings" -> had.count(finding =>
                !current.placements.exists((other, placed) => other == finding && placed != resolved)
              )
            ).filter(_._2 > 0)
            val refs = own.map((what, count) =>
              Place.Problem.Reference(
                Place.Problem.Reference.What.lifted(what),
                Place.Problem.Reference.Count.lifted(count)
              )
            ) ++ referred.map(_._2)
            if refs.nonEmpty then Left(NonEmptyVector.one(Place.Problem.Referred(resolved, place.label, refs)))
            else
              val mark = current.placeMarks.get(resolved)
              val _ = changed { (st: CatalogueState) =>
                val unattributed = st
                  .modify(_.overrideCreators)
                  .using(_ - resolved)
                  .modify(_.overrideCreated)
                  .using(_ - resolved)
                  .modify(_.overrideTimes)
                  .using(_ - resolved)
                val recorded = unattributed
                  .modify(_.removalLabels)
                  .using(_.updated(resolved, place.label))
                  .modify(_.removalReasons)
                  .using(kept => reason.fold(kept - resolved)(kept.updated(resolved, _)))
                  .modify(_.removalTimes)
                  .using(kept => exchange.fold(kept)(site => kept.updated(resolved, Bundle.Time.now(site.clock))))
                recorded
                  .modify(_.places)
                  .using(_.removed(resolved))
                  .modify(_.names)
                  .using(_.filterNot(_.placeId == resolved))
                  .modify(_.relations)
                  .using(_.filterNot(r => r.childId == resolved || r.parentId == resolved))
                  .modify(_.footprints)
                  .using(_.filterNot(_.placeId == resolved))
                  .modify(_.links)
                  .using(_.filterNot(_.placeId == resolved))
                  .modify(_.overrides)
                  .using(_.filterNot(_.placeId == resolved))
                  .modify(_.aliases)
                  .using(_.filterNot((_, t) => t == resolved))
                  .modify(_.removals)
                  .using(_ + resolved)
                  .modify(_.placements)
                  .using(_.filterNot((_, placed) => placed == resolved))
                  .modify(_.descriptions)
                  .using(_.filterNot(_.placeId == resolved))
                  .modify(_.types)
                  .using(_.filterNot(_.placeId == resolved))
              }
              buried(place, mark).map(_ =>
                Place.Gone(
                  placeId = resolved,
                  label = place.label,
                  into = None,
                  intoLabel = None,
                  findingsBefore = Place.Gone.Count.lifted(had.size),
                  findingsAfter = Place.Gone.Count.lifted(0),
                  unlocated = Place.Gone.Count
                    .lifted(had.count(finding => !current.placements.exists((id, _) => id == finding)))
                )
              )
      }

    def rename(from: Place.Id, to: Place.Id)(using grant: Granted.CatalogueWrite): Either[Problems, Place.Renamed] =
      state.joined {
        val o = resolveAlias(from)
        current.places.get(o) match
          case None    => Left(NonEmptyVector.one(Place.Problem.Missing(from)))
          case Some(_) =>
            val aliasOf = current.aliases.get(Place.Alias.Alias.lifted(Place.Id.rawOf(to)))
            if current.places.contains(to) then Left(NonEmptyVector.one(Place.Problem.AlreadyExists(to)))
            else if aliasOf.exists(_ != o) then
              Left(NonEmptyVector.one(Place.Problem.Aliased(id = to, aliasOf = aliasOf.get)))
            else
              given WriteTx = new WriteTx {}
              referrers.renamed(from = o, to = to).map { labels =>
                val rewritten = labels.map(l => Place.Renamed.Rewritten.lifted(Referrer.Label.rawOf(l)))
                val _ = changed { (st: CatalogueState) =>
                  st
                    .modify(_.places)
                    .using(ps => ps.removed(o).updated(to, ps(o).modify(_.id).setTo(to)))
                    .modify(_.events)
                    .using(
                      _.map((id, event) =>
                        id -> (if event.placeId.contains(o) then event.modify(_.placeId).setTo(Some(to)) else event)
                      )
                    )
                    .modify(_.placeMarks)
                    .using(marks =>
                      marks
                        .get(o)
                        .fold(marks)(mark => marks.removed(o).updated(to, exchange.fold(mark)(_.touched(mark))))
                    )
                    .modify(_.placePeriods)
                    .using(periods => periods.get(o).fold(periods)(value => periods.removed(o).updated(to, value)))
                    .modify(_.names)
                    .using(_.map(n => if n.placeId == o then n.modify(_.placeId).setTo(to) else n))
                    .modify(_.relations)
                    .using(
                      _.map(r =>
                        r
                          .modify(_.childId)
                          .using(c => if c == o then to else c)
                          .modify(_.parentId)
                          .using(p => if p == o then to else p)
                      )
                    )
                    .modify(_.footprints)
                    .using(_.map(f => if f.placeId == o then f.modify(_.placeId).setTo(to) else f))
                    .modify(_.links)
                    .using(_.map(l => if l.placeId == o then l.modify(_.placeId).setTo(to) else l))
                    .modify(_.overrides)
                    .using(_.map(x => if x.placeId == o then x.modify(_.placeId).setTo(to) else x))
                    .modify(_.aliases)
                    .using(as =>
                      (as - Place.Alias.Alias.lifted(Place.Id.rawOf(to)))
                        .map((a, t) => a -> (if t == o then to else t)) + (Place.Alias.Alias.lifted(
                        Place.Id.rawOf(o)
                      ) -> to)
                    )
                    .modify(_.placements)
                    .using(_.map((finding, placed) => finding -> (if placed == o then to else placed)))
                    .modify(_.placeAliasTimes)
                    .using(times =>
                      exchange.fold(times)(site =>
                        times.updated(Place.Alias.Alias.lift.carried(o), Bundle.Time.now(site.clock))
                      )
                    )
                    .modify(_.descriptions)
                    .using(_.map(d => if d.placeId == o then d.modify(_.placeId).setTo(to) else d))
                    .modify(_.types)
                    .using(_.map(t => if t.placeId == o then t.modify(_.placeId).setTo(to) else t))
                    .modify(_.counts)
                    .using(_.map((k, v) => (if k == o then to else k) -> v))
                }
                Place.Renamed(
                  entity = Place.Renamed.Entity.lifted("place"),
                  from = from,
                  to = to,
                  rewritten = rewritten
                )
              }
      }
