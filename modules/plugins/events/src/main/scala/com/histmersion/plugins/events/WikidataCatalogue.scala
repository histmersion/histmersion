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
  WikidataId
}
import upstreams.dating.CatalogDating
import upstreams.wikidata.WikidataClasses

import scala.language.experimental.captureChecking

final class WikidataCatalogue(
    endpoint: Settings.Text,
    interval: Settings.Number,
    configured: Settings.Text,
    languages: Settings.Text,
    links: CatalogueSettings.Links
) extends EventCatalogue:
  def title: EventCatalogue.Title = EventCatalogue.Title("Wikidata")
  def licence: Licence = Licence("CC0-1.0")
  def citation: EventCatalogue.Citation = EventCatalogue.Citation("Wikidata (CC0), https://www.wikidata.org")
  def home: EventCatalogue.Home = EventCatalogue.Home.of(links.home.plain)
  override def requestIntervalMs: EventCatalogue.RequestIntervalMs =
    EventCatalogue.RequestIntervalMs.of(interval.plain.toInt)
  private def classes: Vector[(WikidataId, WikidataClasses.ClassLabel)] =
    WikidataClasses.parse(WikidataClasses.WikidataText.of(configured.plain))
  def parts(query: CatalogueQuery): Vector[EventCatalogue.ReadPart] =
    classes.map((id, _) => EventCatalogue.ReadPart.of(s"class:${id.plain}"))

  def read(part: EventCatalogue.ReadPart, query: CatalogueQuery, http: Http^): Either[Plugin.Failure, CataloguePage] =
    classes
      .find((id, _) => part.plain == s"class:${id.plain}")
      .toRight(Plugin.Failure.Invalid(Plugin.Failure.Field("part")))
      .flatMap { (id, kind) =>
        val sparql = WikidataCatalogue.query(id, query, languages)
        CatalogueRecord
          .get(http, Http.Url.of(s"${endpoint.plain}?format=json&query=${Text.form(sparql)}"))
          .flatMap(json => WikidataCatalogue.parse(json, CatalogueEvent.Kind.of(kind.plain), links))
          .map(CataloguePage(_))
      }

  override def reread(stored: CatalogueEvent): Option[CatalogueEvent] =
    for
      raw <- stored.raw
      rows <- Json.parse(raw.plain).toOption
      document = Json.obj(Vector("results" -> Json.obj(Vector("bindings" -> rows))))
      fresh <- WikidataCatalogue.parse(document, stored.kind, links).toOption.flatMap(_.headOption)
    yield CatalogueRecord.names(fresh = fresh, stored = stored)

object WikidataCatalogue:
  def query(id: WikidataId, query: CatalogueQuery, languages: Settings.Text): String =
    val upper = CatalogDating.toAstronomical(CatalogDating.HistoricalYear.of(query.to.plain.toLong)).plain
    val lower = query.from.fold("")(year =>
      s" && YEAR(?t) >= ${CatalogDating.toAstronomical(CatalogDating.HistoricalYear.of(year.plain.toLong)).plain}"
    )
    val labels = (languages.plain.split(",").toVector.map(_.trim).filter(_.nonEmpty) :+ "en").distinct.mkString(",")
    s"""SELECT ?item ?itemLabel ?itemDescription ?date ?datePrec ?start ?startPrec ?end ?endPrec ?coord ?locCoord ?legend ?deaths WHERE {
       |  ?item wdt:P31/wdt:P279* wd:${id.plain} .
       |  OPTIONAL { ?item p:P585/psv:P585 [ wikibase:timeValue ?date ; wikibase:timePrecision ?datePrec ] }
       |  OPTIONAL { ?item p:P580/psv:P580 [ wikibase:timeValue ?start ; wikibase:timePrecision ?startPrec ] }
       |  OPTIONAL { ?item p:P582/psv:P582 [ wikibase:timeValue ?end ; wikibase:timePrecision ?endPrec ] }
       |  BIND(COALESCE(?date, ?start, ?end) AS ?t)
       |  FILTER(BOUND(?t) && YEAR(?t) <= $upper$lower)
       |  OPTIONAL { ?item wdt:P625 ?coord }
       |  OPTIONAL { ?item wdt:P276/wdt:P625 ?locCoord }
       |  OPTIONAL { ?item wdt:P31 ?legend . VALUES ?legend { wd:Q24336466 wd:Q122397289 wd:Q26913948 } }
       |  OPTIONAL { ?item wdt:P1120 ?deaths }
       |  SERVICE wikibase:label { bd:serviceParam wikibase:language "$labels". }
       |}""".stripMargin

  def parse(
      json: Json,
      kind: CatalogueEvent.Kind,
      links: CatalogueSettings.Links
  ): Either[Plugin.Failure, Vector[CatalogueEvent]] =
    CatalogueRecord(json)
      .field("results")
      .flatMap(j => CatalogueRecord(j).array("bindings"))
      .toRight(CatalogueRecord.garbled)
      .map { rows =>
        rows.toList
          .flatMap(row =>
            val record = CatalogueRecord(row)
            record.binding("item").filter(_.nonEmpty).map(_ -> record)
          )
          .groupMap(_._1)(_._2)
          .toList
          .sortBy(_._1)
          .flatMap { (uri, records) =>
            def first(key: String): Option[String] = records.iterator.flatMap(_.binding(key)).nextOption()
            def bound(time: String, precision: String): Option[CatalogDating.Bound] =
              records
                .flatMap { record =>
                  record.binding(time).flatMap(t => CatalogDating.isoYear(CatalogDating.XsdYearText.of(t))).map { year =>
                    CatalogDating.wikidata(
                      year,
                      CatalogDating.WikidataPrecision.of(record.binding(precision).flatMap(_.toIntOption).getOrElse(9))
                    )
                  }
                }
                .sortBy(b => b.hi.plain - b.lo.plain)
                .headOption
            val at = bound(time = "date", precision = "datePrec")
            val start = bound(time = "start", precision = "startPrec").orElse(at)
            val end = bound(time = "end", precision = "endPrec").orElse(at)
            val position = first("coord").flatMap(point).orElse(first("locCoord").flatMap(point))
            val legends = records.flatMap(_.binding("legend")).flatMap(_.split('/').lastOption).toSet
            val dates = CatalogDating.span(start = start, end = end)
            uri.split('/').lastOption.filter(_ => start.isDefined || end.isDefined).map { id =>
              CatalogueEvent(
                id = CatalogueEvent.Id.of(id),
                url = CatalogueEvent.Url.of(links.record.plain.replace("{id}", id)),
                label = CatalogueEvent.Label.of(first("itemLabel").getOrElse(id)),
                kind = kind,
                notBefore = dates.notBefore.flatMap(CatalogueRecord.year),
                notAfter = dates.notAfter.flatMap(CatalogueRecord.year),
                beginBy = dates.beginBy.flatMap(CatalogueRecord.year),
                endFrom = dates.endFrom.flatMap(CatalogueRecord.year),
                lat = CatalogueRecord.latitude(position.map(_._1)),
                lon = CatalogueRecord.longitude(position.map(_._2)),
                historicity = CatalogueEvent.Historicity.of(if legends("Q24336466") then "mythic"
                else if legends.exists(id => id == "Q26913948" || id == "Q122397289") then "legendary"
                else "attested"),
                deaths = records
                  .flatMap(_.binding("deaths"))
                  .flatMap(_.toDoubleOption)
                  .filter(_.isFinite)
                  .map(_.toLong)
                  .maxOption
                  .map(CatalogueEvent.Deaths.of),
                wikidata = Option.when(id.matches("Q[1-9][0-9]*"))(WikidataId.of(id)),
                description = first("itemDescription").map(CatalogueEvent.Description.of),
                raw = Some(CatalogueEvent.Raw.of(Json.array(records.map(_.json).toVector).render))
              )
            }
          }
          .toVector
      }

  def point(text: String): Option[(Double, Double)] =
    val content = text.trim.stripPrefix("Point(").stripSuffix(")").trim
    Option.when(text.trim.startsWith("Point(") && text.trim.endsWith(")"))(content.split("\\s+").toVector).flatMap {
      case Vector(lon, lat) => for x <- lon.toDoubleOption; y <- lat.toDoubleOption yield (y, x)
      case _                => None
    }
