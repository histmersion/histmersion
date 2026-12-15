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
  Text
}
import upstreams.dating.CatalogDating

import scala.language.experimental.captureChecking

final class NoaaCatalogue(
    endpoint: Settings.Text,
    pageSize: Settings.Number,
    interval: Settings.Number,
    datasets: Settings.Text,
    links: CatalogueSettings.Links
) extends EventCatalogue:
  def title: EventCatalogue.Title = EventCatalogue.Title("NOAA NCEI Natural Hazards")
  def licence: Licence = Licence("public-domain")
  def citation: EventCatalogue.Citation = EventCatalogue.Citation(
    "National Geophysical Data Center / World Data Service: NCEI/WDS Global Significant Earthquake, Tsunami and Volcano Databases. NOAA National Centers for Environmental Information. https://doi.org/10.7289/V5TD9V7K"
  )
  def home: EventCatalogue.Home = EventCatalogue.Home.of(links.home.plain)
  override def requestIntervalMs: EventCatalogue.RequestIntervalMs =
    EventCatalogue.RequestIntervalMs.of(interval.plain.toInt)
  override def everyPartEachImport: EventCatalogue.EveryPartEachImport =
    EventCatalogue.EveryPartEachImport(literal = true)
  def parts(query: CatalogueQuery): Vector[EventCatalogue.ReadPart] =
    datasets.plain
      .split(",")
      .toVector
      .map(_.trim)
      .flatMap(NoaaCatalogue.Dataset.parse)
      .distinct
      .map(ds => EventCatalogue.ReadPart.of(s"${ds.path}:1"))

  def read(part: EventCatalogue.ReadPart, query: CatalogueQuery, http: Http^): Either[Plugin.Failure, CataloguePage] =
    val parsed = part.plain.split(":").toVector match
      case Vector(dataset, page) =>
        for ds <- NoaaCatalogue.Dataset.parse(dataset); n <- page.toIntOption.filter(_ > 0) yield (ds, n)
      case _ => None
    parsed.toRight(Plugin.Failure.Invalid(Plugin.Failure.Field("part"))).flatMap { (dataset, page) =>
      val path = if dataset == NoaaCatalogue.Dataset.Tsunamis then "tsunamis/events" else dataset.path
      val url = Http.Url.of(s"${endpoint.plain.stripSuffix("/")}/$path?maxYear=${query.to.plain}${query.from
          .fold("")(year => s"&minYear=${year.plain}")}&itemsPerPage=${pageSize.plain}&page=$page")
      CatalogueRecord.get(http, url).flatMap { json =>
        val document = CatalogueRecord(json)
        document.array("items").toRight(CatalogueRecord.garbled).map { items =>
          CataloguePage(
            items.flatMap(item => NoaaCatalogue.record(dataset, item, links)),
            Option.when(page.toLong < document.long("totalPages").getOrElse(1L))(
              CataloguePage.Next.of(s"${dataset.path}:${page.toLong + 1}")
            )
          )
        }
      }
    }

  override def reread(stored: CatalogueEvent): Option[CatalogueEvent] =
    for
      dataset <- NoaaCatalogue.Dataset.values.find(ds => stored.id.plain.startsWith(ds.singular + ":"))
      raw <- stored.raw
      json <- Json.parse(raw.plain).toOption
      fresh <- NoaaCatalogue.record(dataset, json, links)
    yield CatalogueRecord.names(fresh = fresh, stored = stored)

object NoaaCatalogue:
  enum Dataset(val path: String, val singular: String, val kind: String) derives CanEqual:
    case Earthquakes extends Dataset("earthquakes", "earthquake", "earthquake")
    case Volcanoes extends Dataset("volcanoes", "volcano", "eruption")
    case Tsunamis extends Dataset("tsunamis", "tsunami", "tsunami")
  object Dataset:
    def parse(text: String): Option[Dataset] = values.find(_.path == text)

  def record(dataset: Dataset, json: Json, links: CatalogueSettings.Links): Option[CatalogueEvent] =
    val fields = CatalogueRecord(json)
    for
      id <- fields.long("id")
      year <- fields.long("year")
      if dataset != Dataset.Tsunamis || fields.long("eventValidity").forall(_ >= 1)
    yield
      val where = fields.text("locationName").orElse(fields.text("name")).map(titleCase).getOrElse("unknown place")
      val label = if dataset == Dataset.Volcanoes then s"Eruption of ${fields.text("name").getOrElse(where)}"
      else s"${dataset.singular.capitalize}, $where"
      val deaths = fields.long("deathsTotal").orElse(fields.long("deaths"))
      val dated =
        CatalogDating.span(start = Some(CatalogDating.year(CatalogDating.HistoricalYear.of(year))), end = None)
      val description = (Vector(where) ++ fields
        .decimal("eqMagnitude")
        .map(m =>
          if dataset == Dataset.Earthquakes then s"magnitude $m" else s"caused by an earthquake of magnitude $m"
        ) ++
        fields.long("vei").map(v => s"VEI $v") ++ deaths
          .map(n => s"$n deaths recorded") ++ fields.decimal("maxWaterHeight").map(h => s"max. water height $h m"))
        .mkString("; ")
      CatalogueEvent(
        id = CatalogueEvent.Id.of(s"${dataset.singular}:$id"),
        url =
          CatalogueEvent.Url.of(links.record.plain.replace("{dataset}", dataset.singular).replace("{id}", id.toString)),
        label = CatalogueEvent.Label.of(label),
        kind = CatalogueEvent.Kind.of(dataset.kind),
        notBefore = dated.notBefore.flatMap(CatalogueRecord.year),
        notAfter = dated.notAfter.flatMap(CatalogueRecord.year),
        beginBy = dated.beginBy.flatMap(CatalogueRecord.year),
        endFrom = dated.endFrom.flatMap(CatalogueRecord.year),
        lat = CatalogueRecord.latitude(fields.decimal("latitude")),
        lon = CatalogueRecord.longitude(fields.decimal("longitude")),
        historicity = CatalogueEvent.Historicity.of(if fields.long("eventValidity").exists(_ <= 2) then "contested"
        else "attested"),
        vei = fields
          .long("vei")
          .filter(_.isValidInt)
          .filter(_ => dataset == Dataset.Volcanoes)
          .map(v => CatalogueEvent.Vei.of(v.toInt)),
        magnitude =
          fields.decimal("eqMagnitude").filter(_ => dataset == Dataset.Earthquakes).map(CatalogueEvent.Magnitude.of),
        deaths = deaths.map(CatalogueEvent.Deaths.of),
        names = if dataset == Dataset.Volcanoes then
          fields.text("name").map(n => CatalogueEvent.Names.of(s"$n eruption")).toVector
        else Vector.empty,
        description = Some(CatalogueEvent.Description.of(description)),
        group = fields
          .long("volcanoLocationNewNum")
          .filter(_ => dataset == Dataset.Volcanoes)
          .map(n => CatalogueEvent.Group.of(s"volcano:$n")),
        central = CatalogueRecord.year(CatalogDating.HistoricalYear.of(year)),
        raw = Some(CatalogueEvent.Raw.of(json.render))
      )

  def titleCase(text: String): String =
    val lowered = Text.lower(text.trim.replaceAll("\\s+", " "))
    lowered.zipWithIndex.map { (letter, index) =>
      if index == 0 || " (/,-".contains(lowered.charAt(index - 1)) then letter.toUpper else letter
    }.mkString
