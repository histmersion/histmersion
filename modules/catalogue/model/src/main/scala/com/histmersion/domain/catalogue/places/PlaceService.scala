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

object PlaceService:
  final case class Site(modernFrom: Year)

  private[places] def placeKey(text: String): String =
    val withoutAside = text.replaceAll("\\([^)]*\\)", " ")
    val folded = withoutAside.toLowerCase(Locale.ROOT).map(c => if c.isLetterOrDigit then c else ' ')
    val spaced = folded.mkString.replaceAll(" {2,}", " ").trim
    if spaced.startsWith("the ") then spaced.drop(4) else spaced

  private[places] def jsonString(text: String): String =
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

  type DepthLimit = DepthLimit.T
  object DepthLimit extends Newtype[Int, Pure]:
    private[places] def lifted(raw: Int): DepthLimit = carry(raw)
    private[places] def rawOf(value: DepthLimit.T): Int = unwrap(value)

  type GeoJson = GeoJson.T
  object GeoJson extends Newtype[String, Pure]:
    private[places] def lifted(raw: String): GeoJson = carry(raw)
    private[places] def rawOf(value: GeoJson.T): String = unwrap(value)

  trait Repository:
    def search(asked: Place.Search, modernFrom: Year)(using ReadTx): Either[Problems, Vector[Place.Hit]]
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

  def apply(transactor: Transactor, repository: Repository, site: Site): PlaceService =
    Implementation(transactor = transactor, repository = repository, site = site)

  final private class Implementation(transactor: Transactor, repository: Repository, site: Site) extends PlaceService:
    private def resolved(id: Place.Id)(using ReadTx): Place.Id = repository.aliasOf(id).getOrElse(id)

    def search(asked: Place.Search)(using grant: Granted.CatalogueRead): Either[Problems, Vector[Place.Hit]] =
      transactor.read(repository.search(asked, site.modernFrom))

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
      if text.length < 3 then
        val key = placeKey(text)
        placeKey(labelOf(place)) == key || namesOf(place.id, asOf).exists(n => placeKey(nameOf(n.name)) == key)
      else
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
            text.exists(t =>
              Place.Label.rawOf(h.summary.label).toLowerCase(Locale.ROOT).startsWith(t.toLowerCase(Locale.ROOT))
            ) == false,
            -Place.Hit.Findings.rawOf(h.findings),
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
              types = current.types.filter(t => t.placeId == resolved && asOf.forall(t.period.contains)),
              counts = None,
              hasBoundary = if place.geometry.isDefined then Place.HasBoundary.Bounded else Place.HasBoundary.Unbounded,
              descriptions = current.descriptions.filter(d => d.placeId == resolved),
              timeBasis =
                if place.period.start.isDefined then Place.Entry.TimeBasis.Dated else Place.Entry.TimeBasis.Grouping,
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
        current.counts.getOrElse(
          resolved,
          Place.Entry.Counts(
            findings = Place.Hit.Findings.lifted(current.findingCounts.getOrElse(resolved, 0)),
            events = Place.Entry.Counts.Events.lifted(0),
            articles = Place.Entry.Counts.Articles.lifted(0),
            sources = Place.Entry.Counts.Sources.lifted(0)
          )
        )
      )

    private def datingText(dating: Place.Summary.Dating): String =
      dating match
        case Place.Summary.Dating.Stated  => "stated"
        case Place.Summary.Dating.EndOnly => "end-only"
        case Place.Summary.Dating.Unknown => "unknown"

    private def basisOf(place: Place): String =
      if place.period.start.isEmpty && place.period.end.isEmpty then "findings" else "dated"

    private def yearText(year: Year): String =
      Place.Geo.RawYear.rawOf(Place.Geo.RawYear.lift.carried(year)).toString

    def geo(asked: Place.Geo)(using grant: Granted.CatalogueRead): Either[Problems, GeoJson] =
      val n = asked.limit.map(l => Place.Geo.Limit.rawOf(l)).getOrElse(Int.MaxValue).max(1)
      val within = asked.time match
        case Place.Geo.Time.Always                   => None
        case Place.Geo.Time.At(_)                    => None
        case window @ Place.Geo.Time.Within(_, _, _) => Some(window)
      val candidates = current.places.values.toVector
        .filter(p => p.geometry.isDefined)
        .filter(p => asked.kind.forall(k => k == p.kind))
        .filter(p =>
          asked.time match
            case Place.Geo.Time.Always          => true
            case Place.Geo.Time.At(year)        => p.period.contains(year)
            case Place.Geo.Time.Within(f, t, _) => p.period.overlaps(Place.Period(Some(f), Some(t)))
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
            p.period.start.map(v => s""","periodStart":${yearText(v)}""").getOrElse("") +
              p.period.end.map(v => s""","periodEnd":${yearText(v)}""").getOrElse("")
          case None => ""
        val props =
          s"""{"id":${jsonString(idOf(p))},"label":${jsonString(labelOf(p))},"kind":${jsonString(kindOf(p.kind))},""" +
            s""""hasBoundary":${p.geometry.exists(g => Place.Geometry.rawOf(g).contains("\"Polygon\""))},""" +
            s""""dating":"${datingText(datingOf(p.period))}","basis":"${basisOf(p)}"""" + windowFields + "}"
        s"""{"type":"Feature","properties":$props,"geometry":${Place.Geometry.rawOf(p.geometry.get)}}"""
      }
      Right(GeoJson.lifted(s"""{"type":"FeatureCollection","features":[${features.mkString(",")}]}"""))

    private def resolveAlias(id: Place.Id): Place.Id =
      current.aliases.getOrElse(Place.Alias.Alias.lifted(Place.Id.rawOf(id)), id)
