package com.histmersion
package plugins.events

import plugin.api.{
  CatalogueEvent,
  CataloguePage,
  CatalogueQuery,
  EventCatalogue,
  Http,
  Json,
  Licence,
  Plugin,
  Settings,
  Text,
  Year
}
import upstreams.dating.CatalogDating

import scala.annotation.tailrec
import scala.language.experimental.captureChecking

final class GvpCatalogue(
    endpoint: Settings.Text,
    pageSize: Settings.Number,
    windowYears: Settings.Number,
    interval: Settings.Number,
    floor: Settings.Number,
    minimum: Settings.Number,
    links: CatalogueSettings.Links
) extends EventCatalogue:
  def title: EventCatalogue.Title = EventCatalogue.Title("Smithsonian Global Volcanism Program")
  def licence: Licence = Licence("Smithsonian Terms of Use (non-commercial use with attribution)")
  def citation: EventCatalogue.Citation = EventCatalogue.Citation(
    "Global Volcanism Program, Volcanoes of the World (v. 5.x), Smithsonian Institution, compiled by Venzke, E. https://doi.org/10.5479/si.GVP.VOTW5-2024.5.2"
  )
  def home: EventCatalogue.Home = EventCatalogue.Home.of(links.home.plain)
  override def requestIntervalMs: EventCatalogue.RequestIntervalMs =
    EventCatalogue.RequestIntervalMs.of(interval.plain.toInt)
  override def floorYear: Option[Year] = CatalogueRecord.year(CatalogDating.HistoricalYear.of(floor.plain))

  def parts(query: CatalogueQuery): Vector[EventCatalogue.ReadPart] =
    val begin = query.from.fold(minimum.plain)(_.plain.toLong)
    @tailrec def windows(first: Long, reversed: List[EventCatalogue.ReadPart]): Vector[EventCatalogue.ReadPart] =
      if first > query.to.plain.toLong then reversed.reverse.toVector
      else
        val last = (first + windowYears.plain - 1).min(query.to.plain.toLong)
        windows(last + 1, EventCatalogue.ReadPart.of(s"years:$first..$last") :: reversed)
    windows(begin, Nil)

  def read(part: EventCatalogue.ReadPart, query: CatalogueQuery, http: Http^): Either[Plugin.Failure, CataloguePage] =
    part.plain.stripPrefix("years:").split("\\.\\.").toVector.flatMap(_.toLongOption) match
      case Vector(first, last) if part.plain.startsWith("years:") && first <= last =>
        val filter = Text.form(s"StartDateYear>=$first AND StartDateYear<=$last")
        val url = Http.Url.of(
          s"${endpoint.plain}?service=WFS&version=2.0.0&request=GetFeature&typeNames=${Text.form("GVP-VOTW:Smithsonian_VOTW_Holocene_Eruptions")}&outputFormat=${Text.form("application/json")}&count=${pageSize.plain}&CQL_FILTER=$filter"
        )
        CatalogueRecord.get(http, url).flatMap(json => GvpCatalogue.parse(json, links))
      case _ => Left(Plugin.Failure.Invalid(Plugin.Failure.Field("part")))

  override def reread(stored: CatalogueEvent): Option[CatalogueEvent] =
    stored.raw
      .flatMap(raw => Json.parse(raw.plain).toOption)
      .flatMap(json => GvpCatalogue.record(json, links))
      .map(fresh => CatalogueRecord.names(fresh = fresh, stored = stored))
      .orElse(Option.when(stored.central.isEmpty)(GvpCatalogue.legacy(stored)))

object GvpCatalogue:
  def parse(json: Json, links: CatalogueSettings.Links): Either[Plugin.Failure, CataloguePage] =
    val document = CatalogueRecord(json)
    document.array("features").toRight(CatalogueRecord.garbled).flatMap { rows =>
      val events = rows.flatMap(row => record(row, links))
      val total = document.long("numberMatched").orElse(document.long("totalFeatures"))
      Either.cond(
        total.forall(_ <= events.size),
        CataloguePage(events),
        Plugin.Failure.Invalid(Plugin.Failure.Field("events.gvp.page-size"))
      )
    }

  def record(json: Json, links: CatalogueSettings.Links): Option[CatalogueEvent] =
    val feature = CatalogueRecord(json)
    for
      properties <- feature.field("properties")
      fields = CatalogueRecord(properties)
      id <- fields.long("Eruption_Number")
      central <- fields.long("StartDateYear")
      activity = fields.text("Activity_Type")
      if !activity.exists(text => Text.lower(text).contains("discredited"))
    yield
      val volcano = fields.text("Volcano_Name").getOrElse("unnamed volcano")
      val group = fields.long("Volcano_Number")
      val margin = fields.long("StartDateYearUncertainty").filter(_ > 0)
      val first = CatalogDating.year(CatalogDating.HistoricalYear.of(central), margin.map(CatalogDating.YearMargin.of))
      val last = fields
        .long("EndDateYear")
        .map(y =>
          CatalogDating.year(
            CatalogDating.HistoricalYear.of(y),
            fields.long("EndDateYearUncertainty").map(CatalogDating.YearMargin.of)
          )
        )
      val dated = CatalogDating.span(start = Some(first), end = last)
      val point =
        feature.field("geometry").flatMap(g => CatalogueRecord(g).array("coordinates")).getOrElse(Vector.empty)
      val vei = fields.long("ExplosivityIndexMax").filter(_.isValidInt).map(_.toInt)
      val description = (Vector(activity.fold(s" at $volcano")(text => s"$text at $volcano")) ++ vei
        .map(v => s"VEI $v") ++ fields.text("ActivityArea").map(a => s"area: $a")).mkString("; ")
      CatalogueEvent(
        id = CatalogueEvent.Id.of(id.toString),
        url = CatalogueEvent.Url.of(group.fold(links.home.plain)(n => links.record.plain.replace("{id}", n.toString))),
        label = CatalogueEvent.Label.of(s"Eruption of $volcano"),
        kind = CatalogueEvent.Kind("eruption"),
        notBefore = dated.notBefore.flatMap(CatalogueRecord.year),
        notAfter = dated.notAfter.flatMap(CatalogueRecord.year),
        beginBy = dated.beginBy.flatMap(CatalogueRecord.year),
        endFrom = dated.endFrom.flatMap(CatalogueRecord.year),
        lat = CatalogueRecord.latitude(point.lift(1).flatMap(_.asDecimal).map(_.toDouble)),
        lon = CatalogueRecord.longitude(point.headOption.flatMap(_.asDecimal).map(_.toDouble)),
        historicity = CatalogueEvent.Historicity.of(
          if activity.exists(text => Text.lower(text).contains("uncertain")) || fields
              .text("StartDateYearModifier")
              .contains("?")
          then "contested"
          else "attested"
        ),
        vei = vei.map(CatalogueEvent.Vei.of),
        names = Vector(CatalogueEvent.Names.of(s"$volcano eruption")),
        description = Some(CatalogueEvent.Description.of(description)),
        group = group.map(n => CatalogueEvent.Group.of(s"volcano:$n")),
        central = CatalogueRecord.year(CatalogDating.HistoricalYear.of(central)),
        plusMinus = margin.map(CatalogueEvent.PlusMinus.of),
        datingMethod = fields.text("StartEvidenceMethod").map(CatalogueEvent.DatingMethod.of),
        raw = Some(CatalogueEvent.Raw.of(json.render))
      )

  def legacy(stored: CatalogueEvent): CatalogueEvent =
    val dated = CatalogDating.centralOf(
      CatalogDating.Span(
        notBefore = stored.notBefore.map(y => CatalogDating.HistoricalYear.of(y.plain.toLong)),
        beginBy = stored.beginBy.map(y => CatalogDating.HistoricalYear.of(y.plain.toLong)),
        endFrom = stored.endFrom.map(y => CatalogDating.HistoricalYear.of(y.plain.toLong)),
        notAfter = stored.notAfter.map(y => CatalogDating.HistoricalYear.of(y.plain.toLong))
      )
    )
    val clauses = stored.description.toVector.flatMap(_.plain.split(";\\s*").toVector)
    CatalogueEvent(
      id = stored.id,
      url = stored.url,
      label = stored.label,
      kind = stored.kind,
      notBefore = stored.notBefore,
      notAfter = stored.notAfter,
      beginBy = stored.beginBy,
      endFrom = stored.endFrom,
      lat = stored.lat,
      lon = stored.lon,
      historicity = stored.historicity,
      vei = stored.vei,
      magnitude = stored.magnitude,
      deaths = stored.deaths,
      wikidata = stored.wikidata,
      names = stored.names,
      description = Option.when(clauses.exists(!_.startsWith("dated by ")))(
        CatalogueEvent.Description.of(clauses.filterNot(_.startsWith("dated by ")).mkString("; "))
      ),
      group = stored.group,
      central = dated.flatMap(d => CatalogueRecord.year(d._1)),
      plusMinus = dated.map(_._2).filter(_.plain > 0).map(m => CatalogueEvent.PlusMinus.of(m.plain)),
      datingMethod = stored.datingMethod.orElse(
        clauses
          .find(_.startsWith("dated by "))
          .map(c => CatalogueEvent.DatingMethod.of(c.stripPrefix("dated by ").trim))
      ),
      raw = stored.raw
    )
