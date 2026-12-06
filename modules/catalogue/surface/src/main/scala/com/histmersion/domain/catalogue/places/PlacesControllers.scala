package com.histmersion.domain.catalogue.places

import com.histmersion.api.catalogue.places.{Place as WirePlace, PlacesOperations}
import com.histmersion.api.kernel.time.Year as WireYear
import com.histmersion.domain.kernel.creator.Creator
import com.histmersion.domain.kernel.grant.Granted
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.domain.kernel.time.Year
import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.text.Show.shown
import com.histmersion.util.nonempty.NonEmptyVector
import io.github.iltotore.iron.constraint.any.Pure

final class PlacesControllers(places: PlaceService, limits: PlacesControllers.Limits):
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

object PlacesControllers:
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
      lang = WirePlace.Lang.lift.carried(name.lang)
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
          lang = WirePlace.Lang.lift.carried(d.lang),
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
