package com.histmersion.domain.catalogue.places

import com.histmersion.domain.kernel.database.{ReadTx, Transactor}
import com.histmersion.domain.kernel.grant.Granted
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.domain.kernel.time.Year
import com.histmersion.kernel.Newtype
import com.histmersion.util.nonempty.NonEmptyVector
import io.github.iltotore.iron.constraint.any.Pure
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference

trait PlaceService:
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
  def resolveAlias(id: Place.Id): Place.Id

object PlaceService:
  type DepthLimit = DepthLimit.T
  object DepthLimit extends Newtype[Int, Pure]:
    private[places] def lifted(raw: Int): DepthLimit = carry(raw)
    private[places] def rawOf(value: DepthLimit.T): Int = unwrap(value)

  type GeoJson = GeoJson.T
  object GeoJson extends Newtype[String, Pure]:
    private[places] def lifted(raw: String): GeoJson = carry(raw)
    private[places] def rawOf(value: GeoJson.T): String = unwrap(value)

  trait Repository:
    def search(asked: Place.Search)(using ReadTx): Either[Problems, Vector[Place.Hit]]
    def get(id: Place.Id, asOf: Option[Year])(using ReadTx): Either[Problems, Option[Place.Entry]]
    def counts(id: Place.Id)(using ReadTx): Either[Problems, Place.Entry.Counts]
    def children(id: Place.Id, asOf: Option[Year])(using ReadTx): Either[Problems, Vector[Place.Summary]]
    def tree(id: Place.Id, asOf: Option[Year], depth: Option[DepthLimit])(using
        ReadTx
    ): Either[Problems, Vector[Place.TreeRow]]
    def footprints(id: Place.Id, asOf: Option[Year])(using ReadTx): Either[Problems, Vector[Place.Footprint]]
    def links(id: Place.Id)(using ReadTx): Either[Problems, Vector[Place.Link]]
    def manualNames(id: Option[Place.Id])(using ReadTx): Either[Problems, Vector[ManualName]]
    def overrides(id: Option[Place.Id])(using ReadTx): Either[Problems, Vector[OverrideView]]
    def geo(asked: Place.Geo)(using ReadTx): Either[Problems, GeoJson]
    def aliasOf(id: Place.Id)(using ReadTx): Option[Place.Id]

  def apply(transactor: Transactor, repository: Repository): PlaceService =
    Implementation(transactor = transactor, repository = repository)

  final private class Implementation(transactor: Transactor, repository: Repository) extends PlaceService:
    def search(asked: Place.Search)(using grant: Granted.CatalogueRead): Either[Problems, Vector[Place.Hit]] =
      transactor.read(repository.search(asked))

    def get(id: Place.Id, asOf: Option[Year])(using grant: Granted.CatalogueRead): Either[Problems, Place.Entry] =
      val resolved = resolveAlias(id)
      transactor.read(repository.get(resolved, asOf)).flatMap {
        case Some(entry) => Right(entry)
        case None        => Left(NonEmptyVector.one(Place.Problem.Missing(id)))
      }

    def counts(id: Place.Id)(using grant: Granted.CatalogueRead): Either[Problems, Place.Entry.Counts] =
      transactor.read(repository.counts(resolveAlias(id)))

    def children(id: Place.Id, asOf: Option[Year])(using
        grant: Granted.CatalogueRead
    ): Either[Problems, Vector[Place.Summary]] =
      transactor.read(repository.children(resolveAlias(id), asOf))

    def tree(id: Place.Id, asOf: Option[Year], depth: Option[DepthLimit])(using
        grant: Granted.CatalogueRead
    ): Either[Problems, Vector[Place.TreeRow]] =
      transactor.read(repository.tree(resolveAlias(id), asOf, depth))

    def footprints(id: Place.Id, asOf: Option[Year])(using
        grant: Granted.CatalogueRead
    ): Either[Problems, Vector[Place.Footprint]] =
      transactor.read(repository.footprints(resolveAlias(id), asOf))

    def links(id: Place.Id)(using grant: Granted.CatalogueRead): Either[Problems, Vector[Place.Link]] =
      transactor.read(repository.links(resolveAlias(id)))

    def manualNames(id: Option[Place.Id])(using
        grant: Granted.CatalogueRead
    ): Either[Problems, Vector[ManualName]] =
      transactor.read(repository.manualNames(id.map(resolveAlias)))

    def overrides(id: Option[Place.Id])(using
        grant: Granted.CatalogueRead
    ): Either[Problems, Vector[OverrideView]] =
      transactor.read(repository.overrides(id.map(resolveAlias)))

    def geo(asked: Place.Geo)(using grant: Granted.CatalogueRead): Either[Problems, GeoJson] =
      transactor.read(repository.geo(asked))

    def resolveAlias(id: Place.Id): Place.Id =
      transactor.read(repository.aliasOf(id)).getOrElse(id)

  final class InMemory(state: AtomicReference[CatalogueState]) extends PlaceService:
    private def current: CatalogueState = state.get()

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

    private def matches(text: String, place: Place, asOf: Option[Year]): Boolean =
      val folded = text.toLowerCase(Locale.ROOT)
      labelOf(place).toLowerCase(Locale.ROOT).contains(folded) ||
      namesOf(place.id, asOf).exists(n => nameOf(n.name).toLowerCase(Locale.ROOT).contains(folded))

    def search(asked: Place.Search)(using grant: Granted.CatalogueRead): Either[Problems, Vector[Place.Hit]] =
      val text = asked.text.map(t => Place.Search.Text.rawOf(t).trim).filter(_.nonEmpty)
      val hits = current.places.values.toVector
        .filterNot(p => current.removals.contains(p.id))
        .filter(p => visible(p, asked.asOf))
        .filter(p => text.forall(t => matches(t, p, asked.asOf)))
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
            findings = Place.Hit.Findings.lifted(current.findingCounts.getOrElse(p.id, 0))
          )
        }
        .sortBy(h =>
          (
            text.exists(t =>
              Place.Label.rawOf(h.summary.label).toLowerCase(Locale.ROOT) == t.toLowerCase(Locale.ROOT)
            ) == false,
            Place.Label.rawOf(h.summary.label).length,
            Place.Id.rawOf(h.summary.id)
          )
        )
      Right(asked.limit.map(l => hits.take(Place.Search.Limit.rawOf(l))).getOrElse(hits))

    def get(id: Place.Id, asOf: Option[Year])(using grant: Granted.CatalogueRead): Either[Problems, Place.Entry] =
      val resolved = resolveAlias(id)
      current.places.get(resolved) match
        case Some(place) =>
          val over = current.overrides.find(_.placeId == resolved)
          Right(
            Place.Entry(
              place = summaryOf(place, asOf),
              geometry = place.geometry,
              parents = parentsOf(resolved, asOf).flatMap(current.places.get).map(p => summaryOf(p, asOf)),
              children = childrenOf(resolved, asOf).flatMap(current.places.get).map(p => summaryOf(p, asOf)),
              findings = Place.Hit.Findings.lifted(current.findingCounts.getOrElse(resolved, 0)),
              asOf = asOf,
              contested = contestedOf(over),
              footprints = footprintsOf(resolved, asOf),
              links = current.links.filter(_.placeId == resolved),
              types = Vector.empty,
              counts = None,
              hasBoundary = if place.geometry.isDefined then Place.HasBoundary.Bounded else Place.HasBoundary.Unbounded,
              descriptions = Vector.empty,
              timeBasis =
                if place.period.start.isDefined then Place.Entry.TimeBasis.Dated else Place.Entry.TimeBasis.Undated,
              locationPrecision = Place.Entry.LocationPrecision.Stated,
              siteType = None,
              record = Place.Record.empty,
              creator = None,
              createdAt = None
            )
          )
        case None => Left(NonEmptyVector.one(Place.Problem.Missing(id)))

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
                findings = Place.Hit.Findings.lifted(current.findingCounts.getOrElse(place.id, 0)),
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
    ): Either[Problems, Vector[ManualName]] =
      val wanted = id.map(resolveAlias)
      Right(
        current.names
          .filter(n => Place.Name.Manual.rawOf(n.manual) && wanted.forall(_ == n.placeId))
          .flatMap(n => current.places.get(n.placeId).map(p => ManualName(n.placeId, p.label, n.name, n.lang)))
      )

    def overrides(id: Option[Place.Id])(using
        grant: Granted.CatalogueRead
    ): Either[Problems, Vector[OverrideView]] =
      val wanted = id.map(resolveAlias)
      Right(
        current.overrides
          .filter(o => wanted.forall(_ == o.placeId))
          .flatMap(o => current.places.get(o.placeId).map(p => view(o, p)))
      )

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

    def counts(id: Place.Id)(using grant: Granted.CatalogueRead): Either[Problems, Place.Entry.Counts] =
      val resolved = resolveAlias(id)
      Right(
        Place.Entry.Counts(
          findings = Place.Hit.Findings.lifted(current.findingCounts.getOrElse(resolved, 0)),
          events = Place.Entry.Counts.Events.lifted(0),
          articles = Place.Entry.Counts.Articles.lifted(0),
          sources = Place.Entry.Counts.Sources.lifted(0)
        )
      )

    def geo(asked: Place.Geo)(using grant: Granted.CatalogueRead): Either[Problems, GeoJson] =
      Right(
        GeoJson.lifted(
          s"""{"type":"FeatureCollection","features":[${current.places.values.toVector
              .filter(p => p.geometry.isDefined)
              .filter(p => asked.kind.forall(k => k == p.kind))
              .filter(p =>
                asked.time match
                  case Place.Geo.Time.Always          => true
                  case Place.Geo.Time.At(year)        => p.period.contains(year)
                  case Place.Geo.Time.Within(f, t, _) => p.period.overlaps(Place.Period(Some(f), Some(t)))
              )
              .map(p =>
                s"""{"type":"Feature","geometry":${Place.Geometry
                    .rawOf(p.geometry.get)},"properties":{"basis":"dated","dating":"${datingOf(
                    p.period
                  ).toString.toLowerCase(Locale.ROOT)}","hasBoundary":${p.geometry.isDefined},"id":"${idOf(
                    p
                  )}","kind":"${kindOf(p.kind)}","label":"${labelOf(p)}"}}"""
              )
              .mkString(",")}]}"""
        )
      )

    def resolveAlias(id: Place.Id): Place.Id =
      current.aliases.getOrElse(Place.Alias.Alias.lifted(Place.Id.rawOf(id)), id)
