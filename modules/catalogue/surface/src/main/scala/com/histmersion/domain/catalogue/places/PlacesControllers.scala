package com.histmersion
package domain.catalogue.places

import api.catalogue.places.{Place as WirePlace, PlacesOperations}
import api.kernel.time.Year as WireYear
import domain.catalogue.places.refinement.SiteType
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import kernel.Newtype
import kernel.boundary.text.Show.shown
import util.jobs.Job
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure

import java.util.Locale

import scala.caps.SharedCapability

final class PlacesControllers(
    places: PlaceService,
    limits: PlacesControllers.Limits,
    refinement: SiteType.Runner^ = SiteType.Runner.unavailable
) extends SharedCapability:
  import PlacesControllers.*

  def search(
      query: Option[PlacesOperations.Query],
      asOf: Option[WireYear],
      limit: Option[PlacesOperations.Limit]
  )(using granted: Granted.CatalogueRead): Either[Problems, Vector[WirePlace.Hit]] =
    for
      at <- year("asOf", asOf)
      asked = Place.Search(
        text = query.map(value => Place.Search.Text.lift.carried(value)),
        asOf = at,
        limit = Some(Place.Search.Limit.lifted(page(limits, limit.map(l => l.shown.toInt), limits.search.shown.toInt)))
      )
      found <- places.search(asked)
    yield found.map(wireHit)

  def geo(
      kind: Option[WirePlace.Kind],
      asOf: Option[WireYear],
      limit: Option[PlacesOperations.Limit],
      from: Option[WireYear],
      to: Option[WireYear],
      pick: Option[PlacesOperations.Pick]
  )(using granted: Granted.CatalogueRead): Either[Problems, PlacesOperations.GeoJson] =
    for
      at <- year("asOf", asOf)
      lo <- year("from", from)
      hi <- year("to", to)
      picked <- pickOf(pick)
      asked = Place.Geo(
        kind = kind.map(value => Place.Kind.lift.carried(value)),
        time = Place.Geo.Pick.resolve(at, lo, hi, picked),
        limit = Some(Place.Geo.Limit.lifted(geoLimit(limits, limit)))
      )
      found <- places.geo(asked)
    yield PlacesOperations.GeoJson.lift.carried(found)

  def show(id: WirePlace.Id, asOf: Option[WireYear], counts: Option[Boolean])(using
      granted: Granted.CatalogueRead
  ): Either[Problems, WirePlace.Detail] =
    for
      at <- year("asOf", asOf)
      found <- places.get(Place.Id.lift.carried(id), at)
      held <-
        if counts.contains(true) then places.counts(Place.Id.lift.carried(id)).map(Some(_))
        else Right(None)
    yield wireDetail(found, held)

  def children(id: WirePlace.Id, asOf: Option[WireYear])(using
      granted: Granted.CatalogueRead
  ): Either[Problems, Vector[WirePlace.Summary]] =
    for
      at <- year("asOf", asOf)
      found <- places.children(Place.Id.lift.carried(id), at)
    yield found.take(page(limits, None, limits.children.shown.toInt)).map(wireSummary)

  def tree(id: WirePlace.Id, asOf: Option[WireYear], depth: Option[PlacesOperations.Depth])(using
      granted: Granted.CatalogueRead
  ): Either[Problems, Vector[WirePlace.TreeRow]] =
    for
      at <- year("asOf", asOf)
      asked = depth.map(d => PlaceService.DepthLimit.lifted(d.shown.toInt)).orElse(Some(treeDepth(limits)))
      found <- places.tree(Place.Id.lift.carried(id), at, asked)
    yield found.take(page(limits, None, limits.tree.shown.toInt)).map(wireTreeRow)

  def footprints(id: WirePlace.Id, asOf: Option[WireYear])(using
      granted: Granted.CatalogueRead
  ): Either[Problems, Vector[WirePlace.Footprint]] =
    for
      at <- year("asOf", asOf)
      found <- places.footprints(Place.Id.lift.carried(id), at)
    yield found.map(wireFootprint)

  def links(id: WirePlace.Id)(using granted: Granted.CatalogueRead): Either[Problems, Vector[WirePlace.Link]] =
    places.links(Place.Id.lift.carried(id)).map(_.map(wireLink))

  def names(place: Option[WirePlace.Id])(using
      granted: Granted.CatalogueRead
  ): Either[Problems, Vector[WirePlace.ManualName]] =
    places.manualNames(place.map(value => Place.Id.lift.carried(value))).map(_.map(wireManualName))

  def overrides(place: Option[WirePlace.Id])(using
      granted: Granted.CatalogueRead
  ): Either[Problems, Vector[WirePlace.Override]] =
    places.overrides(place.map(value => Place.Id.lift.carried(value))).map(_.map(wireOverride))

  def addPlace(body: WirePlace.AddBody)(using granted: Granted.CatalogueWrite): Either[Problems, WirePlace.Summary] =
    for
      label <- text(name = "label", raw = body.label.shown)
      kind <- kindOf(body.kind)
      id <- idOf(body.id, label)
      point <- pointOf(body.lon, body.lat)
      source <- text(name = "source", raw = body.source.shown)
      period <- periodOf(body.periodStart, body.periodEnd)
      lang <- langOf(body.lang)
      names <- body.names
        .getOrElse(Vector.empty)
        .foldLeft[Either[Problems, Vector[Place.Name.Value]]](Right(Vector.empty)) { (soFar, n) =>
          soFar.flatMap(ns => nameText(n).map(v => ns :+ v))
        }
      added <- places.add(
        Place.Add(
          id = id,
          label = Place.Label.lifted(label),
          kind = kind,
          point = point,
          source = Place.Source.lifted(source),
          names = names,
          lang = lang,
          period = period
        )
      )(using creator(granted.principal))(using granted)
    yield wireSummary(added)

  def nameAdd(id: WirePlace.Id, body: WirePlace.NameBody)(using
      granted: Granted.CatalogueWrite
  ): Either[Problems, WirePlace.NameChanged] =
    for
      name <- nameText(body.name)
      lang <- langOf(body.lang)
      changed <- places.addName(Place.Id.lift.carried(id), name, lang)(using granted)
    yield wireNameChanged(changed)

  def nameRemove(id: WirePlace.Id, body: WirePlace.NameBody)(using
      granted: Granted.CatalogueWrite
  ): Either[Problems, WirePlace.NameChanged] =
    for
      name <- nameText(body.name)
      lang <- langOf(body.lang)
      changed <- places.removeName(Place.Id.lift.carried(id), name, lang)(using granted)
    yield wireNameChanged(changed)

  def setOverride(id: WirePlace.Id, body: WirePlace.OverrideBody)(using
      granted: Granted.CatalogueWrite
  ): Either[Problems, WirePlace.OverrideChanged] =
    for
      kind <- optional(body.kind, kindOf)
      period <-
        if body.periodStart.isDefined || body.periodEnd.isDefined then
          for
            lo <- year(name = "periodStart", value = body.periodStart)
            hi <- year(name = "periodEnd", value = body.periodEnd)
            _ <- (lo, hi) match
              case (Some(a), Some(b)) if Ordering[Year].gt(a, b) =>
                Left(NonEmptyVector.one(Place.Problem.InvertedPeriod(start = a, end = b)))
              case _ => Right(())
          yield Some((lo, hi))
        else Right(None)
      point <- (body.pointLat, body.pointLon) match
        case (Some(lat), Some(lon)) => pointOf(lon, lat).map(Some(_))
        case (None, None)           => Right(None)
        case _                      =>
          Left(
            NonEmptyVector.one(
              Place.Problem.Inconsistent(
                Vector(Place.Malformed.lifted("pointLat"), Place.Malformed.lifted("pointLon"))
              )
            )
          )
      reason <- reasonOf(body.reason)
      reset = body.reset.exists(_.shown == "true")
      edit <- editOf(kind, period, point, reason, reset)
      changed <- places.setOverride(Place.Id.lift.carried(id), edit)(using creator(granted.principal))(using granted)
    yield wireOverrideChanged(changed)

  def merge(id: WirePlace.Id, body: WirePlace.MergeBody)(using
      granted: Granted.CatalogueWrite
  ): Either[Problems, WirePlace.Gone] =
    for
      _ <- reasonOf(body.reason)
      into <- idOf(Some(body.into), "")
      gone <- places.merge(Place.Id.lift.carried(id), into)(using granted)
    yield wireGone(gone)

  def remove(id: WirePlace.Id, body: WirePlace.RemoveBody)(using
      granted: Granted.CatalogueWrite
  ): Either[Problems, WirePlace.Gone] =
    for
      reason <- reasonOf(body.reason)
      gone <- places.remove(Place.Id.lift.carried(id), reason)(using granted)
    yield wireGone(gone)

  def rename(id: WirePlace.Id, body: WirePlace.RenameBody)(using
      granted: Granted.CatalogueWrite
  ): Either[Problems, WirePlace.Renamed] =
    for
      to <- idOf(Some(body.to), "")
      renamed <- places.rename(Place.Id.lift.carried(id), to)(using granted)
    yield wireRenamed(renamed)

  def refineSiteTypes(body: WirePlace.RefineBody)(using
      granted: Granted.CatalogueWrite
  ): Either[Problems, WirePlace.SiteTypesRefineResult] =
    val apply = if body.dryRun.exists(_.shown == "true") then SiteType.Apply.DryRun else SiteType.Apply.Apply
    for started <- refinement.start(
        SiteType.Request(
          apply = apply,
          refresh = if body.refresh.exists(_.shown == "true") then SiteType.Refresh.Refresh else SiteType.Refresh.Reuse,
          limit = body.limit.flatMap(limit => SiteType.Limit.lift.parsed(limit).toOption)
        )
      )
    yield WirePlace.SiteTypesRefineResult(
      pending = WirePlace.Count.lift.carried(started.pending),
      job = started.job.map(id => WirePlace.JobId.lift.carried(JobText.of(id))),
      applied =
        if apply == SiteType.Apply.Apply then WirePlace.Applied(literal = true) else WirePlace.Applied(literal = false)
    )

object PlacesControllers:
  type JobText = JobText.T
  object JobText extends Newtype[String, Pure]:
    def of(id: Id[Job]): JobText = carry(id.shown)

  final case class Limits(
      search: Limits.Search,
      children: Limits.Children,
      tree: Limits.Tree,
      treeDepth: Limits.TreeDepth,
      geoMax: Limits.GeoMax,
      maxPage: Limits.MaxPage
  )

  object Limits:
    type Search = Search.T
    object Search extends Newtype[Int, Pure]

    type Children = Children.T
    object Children extends Newtype[Int, Pure]

    type Tree = Tree.T
    object Tree extends Newtype[Int, Pure]

    type TreeDepth = TreeDepth.T
    object TreeDepth extends Newtype[Int, Pure]

    type GeoMax = GeoMax.T
    object GeoMax extends Newtype[Int, Pure]

    type MaxPage = MaxPage.T
    object MaxPage extends Newtype[Int, Pure]

  private def page(limits: Limits, asked: Option[Int], dflt: Int): Int =
    val cap = limits.maxPage.shown.toInt.max(1)
    asked.filter(_ > 0).map(_.min(cap)).getOrElse(dflt.max(1).min(cap))

  private def treeDepth(limits: Limits): PlaceService.DepthLimit =
    PlaceService.DepthLimit.lifted(limits.treeDepth.shown.toInt.max(1))

  private def geoLimit(limits: Limits, asked: Option[PlacesOperations.Limit]): Int =
    val cap = limits.geoMax.shown.toInt.max(1)
    asked.map(_.shown.toInt).filter(_ > 0).getOrElse(cap).min(cap).max(1)

  private def IdShape = "^[a-z0-9][a-z0-9_.-]*$".r
  private def LangShape = "^[a-z]{2,3}(-[a-z0-9]{2,8})*$".r
  private def MaxName = 200
  private def MaxReason = 500

  private def creator(principal: Principal): Creator = principal match
    case Principal.Anonymous => Creator.Unattributed(Creator.Surface.Internal)
    case Principal.Person(_) => Creator.Manual(Creator.Part.Unrecorded)
    case Principal.Local     => Creator.Manual(Creator.Part.Unrecorded)

  private def editOf(
      kind: Option[Place.Kind],
      period: Option[(Option[Year], Option[Year])],
      point: Option[Place.Point],
      reason: Option[Place.Override.Reason],
      reset: Boolean
  ): Either[Problems, Place.OverrideEdit] =
    if reset then
      if kind.isDefined || period.isDefined || point.isDefined then
        Left(
          NonEmptyVector.one(
            Place.Problem.Inconsistent(
              Vector(
                Place.Malformed.lifted("reset"),
                Place.Malformed.lifted("kind"),
                Place.Malformed.lifted("period"),
                Place.Malformed.lifted("point")
              )
            )
          )
        )
      else Right(Place.OverrideEdit.Reset)
    else if kind.isEmpty && period.isEmpty && point.isEmpty then
      Left(
        NonEmptyVector.one(
          Place.Problem.Inconsistent(
            Vector(
              Place.Malformed.lifted("kind"),
              Place.Malformed.lifted("period"),
              Place.Malformed.lifted("point"),
              Place.Malformed.lifted("reset")
            )
          )
        )
      )
    else if point.isDefined && reason.isEmpty then
      Left(NonEmptyVector.one(Place.Problem.MissingField(Place.Malformed.lifted("reason"))))
    else Right(Place.OverrideEdit.Put(kind = kind, period = period, reason = reason, point = point))

  private def optional[W, A](asked: Option[W], parse: W => Either[Problems, A]): Either[Problems, Option[A]] =
    asked.fold[Either[Problems, Option[A]]](Right(None))(w => parse(w).map(Some(_)))

  private def text(name: String, raw: String): Either[Problems, String] =
    val value = raw.trim.replaceAll("\\s+", " ")
    if value.isEmpty then Left(NonEmptyVector.one(Place.Problem.MissingField(Place.Malformed.lifted(name))))
    else Right(value)

  private def nameText(raw: WirePlace.Name): Either[Problems, Place.Name.Value] =
    for
      value <- text(name = "name", raw = raw.shown)
      checked <-
        if value.length > MaxName then
          Left(
            NonEmptyVector.one(
              Place.Problem.TooLong(
                field = Place.Malformed.lifted("name"),
                length = Place.Malformed.lifted(value.length.toString),
                max = Place.Malformed.lifted(MaxName.toString)
              )
            )
          )
        else Right(value)
    yield Place.Name.Value.lifted(checked)

  private def kindOf(raw: WirePlace.Kind): Either[Problems, Place.Kind] =
    val kind = raw.shown.trim.toLowerCase(Locale.ROOT)
    if Place.Kind.known.contains(kind) then Right(Place.Kind.lifted(kind))
    else
      Left(
        NonEmptyVector.one(
          Place.Problem.UnknownKind(
            Place.Malformed.lifted(raw.shown),
            Place.Kind.known.map(k => Place.Malformed.lifted(k))
          )
        )
      )

  private def slug(label: String): String =
    PlaceService.placeKey(label).replaceAll("[^a-z0-9]+", "_").replaceAll("^_+|_+$", "").take(64)

  private def idOf(asked: Option[WirePlace.Id], label: String): Either[Problems, Place.Id] =
    val raw = asked.map(_.shown.trim).filter(_.nonEmpty).getOrElse(s"local_${slug(label)}")
    if raw == "local_" then Left(NonEmptyVector.one(Place.Problem.MissingField(Place.Malformed.lifted("id"))))
    else if !IdShape.matches(raw) then Left(NonEmptyVector.one(Place.Problem.MalformedId(Place.Malformed.lifted(raw))))
    else Right(Place.Id.lifted(raw))

  private def pointOf(lon: WirePlace.Lon, lat: WirePlace.Lat): Either[Problems, Place.Point] =
    val lo = lon.shown.toDouble
    val la = lat.shown.toDouble
    if lo >= -180 && lo <= 180 && la >= -90 && la <= 90 && !lo.isNaN && !la.isNaN then
      Right(Place.Point(lat = Place.Lat.lifted(la), lon = Place.Lon.lifted(lo)))
    else
      Left(
        NonEmptyVector.one(
          Place.Problem.PointOutOfRange(Place.Lat.lifted(la), Place.Lon.lifted(lo))
        )
      )

  private def periodOf(start: Option[WireYear], end: Option[WireYear]): Either[Problems, Option[Place.Period]] =
    for
      lo <- year(name = "periodStart", value = start)
      hi <- year(name = "periodEnd", value = end)
      period <- (lo, hi) match
        case (None, None)                                    => Right(None)
        case (Some(a), Some(b)) if Ordering[Year].lteq(a, b) =>
          Right(Some(Place.Period(start = Some(a), end = Some(b))))
        case (Some(a), Some(b)) => Left(NonEmptyVector.one(Place.Problem.InvertedPeriod(start = a, end = b)))
        case (Some(a), None)    => Right(Some(Place.Period(start = Some(a), end = Some(a))))
        case (None, Some(b))    => Right(Some(Place.Period(start = Some(b), end = Some(b))))
    yield period

  private def langOf(asked: Option[WirePlace.Lang]): Either[Problems, Option[Place.Name.Lang]] =
    asked.flatMap(l => Place.Name.Lang.written(l.shown)) match
      case None                                  => Right(None)
      case Some(l) if LangShape.matches(l.shown) => Right(Some(l))
      case Some(l) => Left(NonEmptyVector.one(Place.Problem.BadLang(Place.Malformed.lifted(l.shown))))

  private def wireLang(lang: Option[Place.Name.Lang]): WirePlace.Lang =
    lang.fold(WirePlace.Lang(""))(WirePlace.Lang.lift.carried(_))

  private def reasonOf(asked: Option[WirePlace.Reason]): Either[Problems, Option[Place.Override.Reason]] =
    val raw = asked.map(r => r.shown.trim.replaceAll("\\s+", " ")).filter(_.nonEmpty)
    raw match
      case Some(r) if r.length > MaxReason =>
        Left(
          NonEmptyVector.one(
            Place.Problem.TooLong(
              field = Place.Malformed.lifted("reason"),
              length = Place.Malformed.lifted(r.length.toString),
              max = Place.Malformed.lifted(MaxReason.toString)
            )
          )
        )
      case other => Right(other.map(r => Place.Override.Reason.lifted(r)))

  private def year(name: String, value: Option[WireYear]): Either[Problems, Option[Year]] =
    value match
      case None       => Right(None)
      case Some(read) =>
        Year.lift.parsed(read).map(Some(_)).left.map { refusal =>
          NonEmptyVector.one(
            Place.Problem.NotAYear(
              Place.Malformed.lifted(name),
              Place.Malformed.lifted(s"${read.shown}: ${refusal.reason.text}")
            )
          )
        }

  private def pickOf(asked: Option[PlacesOperations.Pick]): Either[Problems, Place.Geo.Pick] =
    asked match
      case None      => Right(Place.Geo.Pick.Mid)
      case Some(raw) =>
        Place.Geo.Pick.parse(raw.shown.trim) match
          case Some(pick) => Right(pick)
          case None       =>
            Left(
              NonEmptyVector.one(
                Place.Problem.UnknownPick(
                  Place.Malformed.lifted(raw.shown),
                  Place.Geo.Pick.known.map(wire => Place.Malformed.lifted(Place.Geo.Pick.Wire.rawOf(wire)))
                )
              )
            )

  private def wireContested(contested: Place.Contested): WirePlace.Contested =
    if contested == Place.Contested.Contested then WirePlace.Contested(literal = true)
    else WirePlace.Contested(literal = false)

  private def wireDating(dating: Place.Summary.Dating): WirePlace.Dating =
    dating match
      case Place.Summary.Dating.Stated  => WirePlace.Dating.Stated
      case Place.Summary.Dating.EndOnly => WirePlace.Dating.EndOnly
      case Place.Summary.Dating.Unknown => WirePlace.Dating.Unknown

  private def wireTimeBasis(basis: Place.Entry.TimeBasis): WirePlace.TimeBasis =
    basis match
      case Place.Entry.TimeBasis.Dated    => WirePlace.TimeBasis.Dated
      case Place.Entry.TimeBasis.Findings => WirePlace.TimeBasis.Findings
      case Place.Entry.TimeBasis.Timeless => WirePlace.TimeBasis.Timeless
      case Place.Entry.TimeBasis.Modern   => WirePlace.TimeBasis.Modern
      case Place.Entry.TimeBasis.Grouping => WirePlace.TimeBasis.Grouping

  private def wirePrecision(precision: Place.Entry.LocationPrecision): WirePlace.LocationPrecision =
    precision match
      case Place.Entry.LocationPrecision.Stated   => WirePlace.LocationPrecision.Stated
      case Place.Entry.LocationPrecision.GridCell => WirePlace.LocationPrecision.GridCell

  private def wirePeriod(period: Place.Period): WirePlace.Period =
    WirePlace.Period(
      start = period.start.map(WireYear.lift.carried(_)),
      end = period.end.map(WireYear.lift.carried(_))
    )

  def wireSummary(summary: Place.Summary): WirePlace.Summary =
    WirePlace.Summary(
      id = WirePlace.Id.lift.carried(summary.id),
      label = WirePlace.Label.lift.carried(summary.label),
      kind = WirePlace.Kind.lift.carried(summary.kind),
      periodStart = summary.periodStart.map(WireYear.lift.carried(_)),
      periodEnd = summary.periodEnd.map(WireYear.lift.carried(_)),
      source = summary.source.map(WirePlace.Source.lift.carried(_)),
      names = WirePlace.Names.lift.carried(summary.names),
      contested = wireContested(summary.contested),
      dating = wireDating(summary.dating),
      importSource = summary.importSource.map(WirePlace.ImportSource.lift.carried(_))
    )

  def wireHit(hit: Place.Hit): WirePlace.Hit =
    val summary = hit.summary
    WirePlace.Hit(
      id = WirePlace.Id.lift.carried(summary.id),
      label = WirePlace.Label.lift.carried(summary.label),
      kind = WirePlace.Kind.lift.carried(summary.kind),
      periodStart = summary.periodStart.map(WireYear.lift.carried(_)),
      periodEnd = summary.periodEnd.map(WireYear.lift.carried(_)),
      source = summary.source.map(WirePlace.Source.lift.carried(_)),
      names = WirePlace.Names.lift.carried(summary.names),
      matchedName = hit.matchedName.map(WirePlace.MatchedName.lift.carried(_)),
      findings = WirePlace.Findings.lift.carried(hit.findings),
      contested = wireContested(summary.contested),
      dating = wireDating(summary.dating),
      importSource = summary.importSource.map(WirePlace.ImportSource.lift.carried(_))
    )

  def wireTreeRow(row: Place.TreeRow): WirePlace.TreeRow =
    WirePlace.TreeRow(
      id = WirePlace.Id.lift.carried(row.id),
      label = WirePlace.Label.lift.carried(row.label),
      kind = WirePlace.Kind.lift.carried(row.kind),
      depth = WirePlace.Depth.lift.carried(row.depth),
      findings = WirePlace.Findings.lift.carried(row.findings),
      contested = wireContested(row.contested)
    )

  def wireFootprint(footprint: Place.Footprint): WirePlace.Footprint =
    WirePlace.Footprint(
      id = WirePlace.FootprintId.lift.carried(footprint.id),
      placeId = WirePlace.Id.lift.carried(footprint.placeId),
      role = WirePlace.Role.lift.carried(footprint.role),
      period = wirePeriod(footprint.period),
      certainty = footprint.certainty.map(WirePlace.Certainty.lift.carried(_)),
      accuracyM = footprint.accuracyM.map(WirePlace.AccuracyM.lift.carried(_)),
      citekey = footprint.citekey.map(WirePlace.Citekey.lift.carried(_))
    )

  def wireLink(link: Place.Link): WirePlace.Link =
    WirePlace.Link(
      placeId = WirePlace.Id.lift.carried(link.placeId),
      scheme = WirePlace.Scheme.lift.carried(link.scheme),
      externalId = WirePlace.ExternalId.lift.carried(link.externalId),
      relation = WirePlace.LinkRelation.lift.carried(link.relation)
    )

  def wireType(typed: Place.Type): WirePlace.Type =
    WirePlace.Type(
      placeId = WirePlace.Id.lift.carried(typed.placeId),
      typeLabel = WirePlace.TypeLabel.lift.carried(typed.typeLabel),
      period = Some(wirePeriod(typed.period)),
      citekey = typed.citekey.map(WirePlace.Citekey.lift.carried(_))
    )

  def wireManualName(name: ManualName): WirePlace.ManualName =
    WirePlace.ManualName(
      placeId = WirePlace.Id.lift.carried(name.placeId),
      label = WirePlace.Label.lift.carried(name.label),
      name = WirePlace.Name.lift.carried(name.name),
      lang = wireLang(name.lang)
    )

  def wireOverride(view: OverrideView): WirePlace.Override =
    WirePlace.Override(
      placeId = WirePlace.Id.lift.carried(view.placeId),
      label = WirePlace.Label.lift.carried(view.label),
      kind = view.kind.map(WirePlace.Kind.lift.carried(_)),
      periodStart = view.period.flatMap(_.start).map(WireYear.lift.carried(_)),
      periodEnd = view.period.flatMap(_.end).map(WireYear.lift.carried(_)),
      periodSet = WirePlace.PeriodSet.lift.carried(view.periodSet),
      reason = view.reason.map(WirePlace.Reason.lift.carried(_)),
      sourceKind = WirePlace.Kind.lift.carried(view.sourceKind),
      sourcePeriodStart = view.sourcePeriod.start.map(WireYear.lift.carried(_)),
      sourcePeriodEnd = view.sourcePeriod.end.map(WireYear.lift.carried(_)),
      updatedAt = WirePlace.UpdatedAt.lift.carried(view.updatedAt),
      lat = view.lat.map(WirePlace.Lat.lift.carried(_)),
      lon = view.lon.map(WirePlace.Lon.lift.carried(_)),
      sourceLat = view.sourceLat.map(WirePlace.Lat.lift.carried(_)),
      sourceLon = view.sourceLon.map(WirePlace.Lon.lift.carried(_))
    )

  def wireNameChanged(changed: Place.NameChanged): WirePlace.NameChanged =
    WirePlace.NameChanged(
      placeId = WirePlace.Id.lift.carried(changed.placeId),
      label = WirePlace.Label.lift.carried(changed.label),
      name = WirePlace.Name.lift.carried(changed.name),
      lang = wireLang(changed.lang),
      added = if changed.added == Place.NameChanged.Added.Added then WirePlace.Added(literal = true)
      else WirePlace.Added(literal = false),
      changed = if changed.changed == Place.NameChanged.Changed.Changed then WirePlace.Changed(literal = true)
      else WirePlace.Changed(literal = false),
      wasImported =
        if changed.wasImported == Place.NameChanged.WasImported.Imported then WirePlace.WasImported(literal = true)
        else WirePlace.WasImported(literal = false)
    )

  def wireOverrideChanged(changed: Place.OverrideChanged): WirePlace.OverrideChanged =
    WirePlace.OverrideChanged(
      placeId = WirePlace.Id.lift.carried(changed.placeId),
      label = WirePlace.Label.lift.carried(changed.label),
      reset = if changed.reset == Place.OverrideChanged.Reset.Reset then WirePlace.Reset(literal = true)
      else WirePlace.Reset(literal = false),
      kindBefore = WirePlace.Kind.lift.carried(changed.kindBefore),
      kindAfter = WirePlace.Kind.lift.carried(changed.kindAfter),
      periodBefore = WirePlace.openPeriodText(
        start = changed.periodBefore.flatMap(_.start).map(WireYear.lift.carried(_)),
        end = changed.periodBefore.flatMap(_.end).map(WireYear.lift.carried(_))
      ),
      periodAfter = WirePlace.openPeriodText(
        start = changed.periodAfter.flatMap(_.start).map(WireYear.lift.carried(_)),
        end = changed.periodAfter.flatMap(_.end).map(WireYear.lift.carried(_))
      ),
      findingsBefore = WirePlace.Count.lift.carried(changed.findingsBefore),
      findingsAfter = WirePlace.Count.lift.carried(changed.findingsAfter),
      unlocated = WirePlace.Count.lift.carried(changed.unlocated),
      latBefore = changed.latBefore.map(WirePlace.Lat.lift.carried(_)),
      lonBefore = changed.lonBefore.map(WirePlace.Lon.lift.carried(_)),
      latAfter = changed.latAfter.map(WirePlace.Lat.lift.carried(_)),
      lonAfter = changed.lonAfter.map(WirePlace.Lon.lift.carried(_))
    )

  def wireGone(gone: Place.Gone): WirePlace.Gone =
    WirePlace.Gone(
      placeId = WirePlace.Id.lift.carried(gone.placeId),
      label = WirePlace.Label.lift.carried(gone.label),
      into = gone.into.map(WirePlace.Id.lift.carried(_)),
      intoLabel = gone.intoLabel.map(WirePlace.Label.lift.carried(_)),
      findingsBefore = WirePlace.Count.lift.carried(gone.findingsBefore),
      findingsAfter = WirePlace.Count.lift.carried(gone.findingsAfter),
      unlocated = WirePlace.Count.lift.carried(gone.unlocated)
    )

  def wireRenamed(renamed: Place.Renamed): WirePlace.Renamed =
    WirePlace.Renamed(
      entity = WirePlace.Entity.lift.carried(renamed.entity),
      from = WirePlace.Id.lift.carried(renamed.from),
      to = WirePlace.Id.lift.carried(renamed.to),
      rewritten = renamed.rewritten.map(WirePlace.Rewritten.lift.carried(_))
    )

  def wireCounts(counts: Place.Entry.Counts): WirePlace.Counts =
    WirePlace.Counts(
      sources = WirePlace.Count.lift.carried(counts.sources),
      findings = WirePlace.Count.lift.carried(counts.findings),
      articles = WirePlace.Count.lift.carried(counts.articles),
      events = WirePlace.Count.lift.carried(counts.events)
    )

  private def wireRecord(record: Place.Record): WirePlace.Record =
    WirePlace.Record(
      dateSource = record.dateSource.map(WirePlace.DateSource.lift.carried(_)),
      designations = record.designations.map { d =>
        WirePlace.Designation(
          id = WirePlace.DesignationId.lift.carried(d.id),
          label = d.label.map(WirePlace.DesignationLabel.lift.carried(_)),
          start = d.start.map(WirePlace.SpanMark.lift.carried(_)),
          end = d.end.map(WirePlace.SpanMark.lift.carried(_))
        )
      },
      periods = record.periods.map { p =>
        WirePlace.RecordPeriod(
          label = p.label.map(WirePlace.DesignationLabel.lift.carried(_)),
          start = p.start.map(WirePlace.SpanMark.lift.carried(_)),
          end = p.end.map(WirePlace.SpanMark.lift.carried(_))
        )
      },
      registers = record.registers.map { r =>
        WirePlace.Register(
          property = WirePlace.RegisterProperty.lift.carried(r.key),
          id = WirePlace.RegisterId.lift.carried(r.value)
        )
      }
    )

  private def wireSurface(surface: Creator.Surface): WirePlace.CreatorSurface =
    surface match
      case Creator.Surface.Rest     => WirePlace.CreatorSurface("rest")
      case Creator.Surface.Mcp      => WirePlace.CreatorSurface("mcp")
      case Creator.Surface.Cli      => WirePlace.CreatorSurface("cli")
      case Creator.Surface.Web      => WirePlace.CreatorSurface("web")
      case Creator.Surface.Internal => WirePlace.CreatorSurface("internal")

  private def wirePart[A](part: Creator.Part[A])(using
      lift: Newtype.Lift[A, String, ?]
  ): Option[WirePlace.CreatorPart] =
    part match
      case Creator.Part.Known(name) => Some(WirePlace.CreatorPart.lift.carried(name))
      case Creator.Part.Unrecorded  => None

  private def wireSurfacePart(part: Creator.Part[Creator.Surface]): Option[WirePlace.CreatorSurface] =
    part match
      case Creator.Part.Known(name) => Some(wireSurface(name))
      case Creator.Part.Unrecorded  => None

  private def wireAgentPart(part: Creator.Part[Creator.Agent]): Option[WirePlace.CreatorPart] =
    part match
      case Creator.Part.Known(agent) =>
        agent match
          case Creator.Agent.Model(definition, _, _)     => Some(WirePlace.CreatorPart.lift.carried(definition))
          case Creator.Agent.RunModels(Some(definition)) => Some(WirePlace.CreatorPart.lift.carried(definition))
          case Creator.Agent.RunModels(None)             => Some(WirePlace.CreatorPart("run-models"))
          case Creator.Agent.Code                        => Some(WirePlace.CreatorPart("code"))
      case Creator.Part.Unrecorded => None

  private def wireCreator(creator: Creator): WirePlace.Creator =
    creator match
      case Creator.Unattributed(surface) =>
        WirePlace.Creator(
          kind = WirePlace.CreatorKind("unattributed"),
          surface = Some(wireSurface(surface)),
          plugin = None,
          workflow = None,
          agent = None,
          job = None
        )
      case Creator.Manual(surface) =>
        WirePlace.Creator(
          kind = WirePlace.CreatorKind("manual"),
          surface = wireSurfacePart(surface),
          plugin = None,
          workflow = None,
          agent = None,
          job = None
        )
      case Creator.Automated(plugin, workflow, agent, surface) =>
        WirePlace.Creator(
          kind = WirePlace.CreatorKind("automated"),
          surface = wireSurfacePart(surface),
          plugin = wirePart(plugin),
          workflow = wirePart(workflow),
          agent = wireAgentPart(agent),
          job = None
        )
      case Creator.Unknown(job) =>
        WirePlace.Creator(
          kind = WirePlace.CreatorKind("unknown"),
          surface = None,
          plugin = None,
          workflow = None,
          agent = None,
          job = job.map(part => WirePlace.CreatorPart.lift.carried(part))
        )

  def wireDetail(entry: Place.Entry, counts: Option[Place.Entry.Counts]): WirePlace.Detail =
    WirePlace.Detail(
      place = wireSummary(entry.place),
      geometry = entry.geometry.map(WirePlace.Geometry.lift.carried(_)),
      parents = entry.parents.map(wireSummary),
      children = entry.children.map(wireSummary),
      findings = WirePlace.Findings.lift.carried(entry.findings),
      asOf = entry.asOf.map(WireYear.lift.carried(_)),
      contested = wireContested(entry.contested),
      footprints = entry.footprints.map(wireFootprint),
      links = entry.links.map(wireLink),
      types = entry.types.map(wireType),
      counts = counts.map(wireCounts),
      hasBoundary =
        if entry.hasBoundary == Place.HasBoundary.Bounded then WirePlace.HasBoundary(literal = true)
        else WirePlace.HasBoundary(literal = false),
      descriptions = entry.descriptions.map { d =>
        WirePlace.Description(
          text = WirePlace.DescriptionText.lift.carried(d.text),
          lang = wireLang(d.lang),
          source = WirePlace.Source.lift.carried(d.importSource)
        )
      },
      timeBasis = wireTimeBasis(entry.timeBasis),
      locationPrecision = wirePrecision(entry.locationPrecision),
      media = Vector.empty,
      siteType = entry.siteType.map(WirePlace.SiteType.lift.carried(_)),
      record = wireRecord(entry.record),
      creator = entry.creator.map(wireCreator),
      createdAt = entry.createdAt.map(WirePlace.CreatedAt.lift.carried(_))
    )
