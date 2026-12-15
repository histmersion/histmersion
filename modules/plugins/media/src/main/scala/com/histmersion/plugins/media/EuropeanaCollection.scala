package com.histmersion
package plugins.media

import plugin.api.{
  Http,
  Json,
  Licence,
  LicenceReader,
  MediaCollection,
  MediaItem,
  MediaMatchRule,
  MediaPlace,
  Plugin,
  Settings,
  Text
}

import io.scalaland.chimney.dsl.*

import scala.language.experimental.captureChecking

final class EuropeanaCollection(conf: MediaSettings, licences: LicenceReader) extends MuseumCollection(conf):
  def title: MediaCollection.Title = MediaCollection.Title("Europeana images")
  override def description: MediaCollection.Description = MediaCollection.Description.of(
    "Europeana's openly licensed images (reusability=open: CC0, PDM, CC BY, CC BY-SA), each record's own edm:rights read from the search and again from the Record API; tied to a place on the map by its dcterms:spatial name or a gazetteer id, and its dates; natural-history specimens and objects made after media.europeana.max-year are refused; needs a personal API key (histmersion.plugins.media-europeana.api-key, a secret reference)" + (if conf.key.isEmpty
                                                                                                                                                                                                                                                                                                                                                                                                                                                       then
                                                                                                                                                                                                                                                                                                                                                                                                                                                         " — NO KEY SET: not asked"
                                                                                                                                                                                                                                                                                                                                                                                                                                                       else
                                                                                                                                                                                                                                                                                                                                                                                                                                                         "")
  )
  override def matchRule: MediaMatchRule =
    MediaMatchRule.PlaceIds(Set(MediaMatchRule.PlaceIds.Deeper("dcterms:spatial")))
  override def check: Either[Plugin.Failure, Unit] = super.check.flatMap(_ =>
    conf.key.toRight(MediaRecord.refused("a Europeana personal API key is required; set api-key")).map(_ => ())
  )
  def search(place: MediaPlace, http: Http^): Either[Plugin.Failure, Vector[Either[Plugin.Failure, MediaItem]]] =
    def phrase(text: String): String = "\"" + text.replace("\"", " ").trim + "\""
    def exclude(field: String, values: Vector[Settings.Text]): String =
      if values.isEmpty then "" else values.map(v => phrase(v.plain)).mkString(s" NOT $field:(", " OR ", ")")
    val excluded = exclude("PROVIDER", conf.excludedProviders) + exclude("proxy_dc_type", conf.excludedTypes)
    val query = s"where:(${phrase(place.label.plain)})$excluded"
    headers
      .flatMap(h =>
        MediaRecord.get(
          http,
          Http.Url.of(
            s"${conf.api.plain.stripSuffix("/")}/record/v2/search.json?query=${Text.form(query)}&reusability=open&media=true&thumbnail=true&qf=${Text.form("TYPE:IMAGE")}&profile=rich&rows=${conf.candidates.plain.max(1).min(100)}"
          ),
          h
        )
      )
      .flatMap { json =>
        val row = MediaRecord(json)
        if row.flag("success").contains(false) then Left(MediaRecord.garbled)
        else
          row
            .array("items")
            .orElse(Option.when(row.long("totalResults").isDefined)(Vector.empty))
            .toRight(MediaRecord.missing("items"))
      }
      .map(_.map(EuropeanaCollection.record(_, conf, licences)))

  override def complete(item: MediaItem, http: Http^): Either[Plugin.Failure, MediaItem] =
    val path =
      item.key.plain.split("/").toVector.filter(_.nonEmpty).map(s => Text.form(s).replace("+", "%20")).mkString("/")
    headers
      .flatMap(h => MediaRecord.get(http, Http.Url.of(s"${conf.api.plain.stripSuffix("/")}/record/v2/$path.json"), h))
      .flatMap(EuropeanaCollection.complete(_, item, conf, licences))

object EuropeanaCollection:
  def thumbnail(source: String, width: Int, conf: MediaSettings): String =
    val hash = Text.md5(Text.utf8Bytes(source))
    s"${conf.api.plain.stripSuffix("/")}/thumbnail/v3/$width/$hash.jpg"

  def record(json: Json, conf: MediaSettings, licences: LicenceReader): Either[Plugin.Failure, MediaItem] =
    val row = MediaRecord(json)
    row.text("id").filter(_.startsWith("/")).toRight(MediaRecord.missing("id")).map { id =>
      val title = row.languages("title").headOption.orElse(row.languages("dcTitleLangAware").headOption).getOrElse(id)
      val author = row.languages("dcCreator").find(v => !v.startsWith("http"))
      val shown = row.languages("edmIsShownBy").headOption
      val source = row
        .languages("edmPreview")
        .headOption
        .flatMap(_.split("\\?", 2).lift(1))
        .toVector
        .flatMap(_.split("&"))
        .flatMap { pair =>
          pair.split("=", 2).toVector match
            case Vector("uri", value) => Text.decodeForm(value)
            case _                    => None
        }
        .headOption
        .orElse(shown)
      val spatial = row.languages("dctermsSpatial")
      val years = row.languages("year").flatMap(_.toLongOption).filter(_ != 0)
      val providers = row.languages("provider")
      val dataProviders = row.languages("dataProvider")
      val excluded = providers
        .find(p => conf.excludedProviders.exists(_.plain.equalsIgnoreCase(p)))
        .map(p => s"an excluded provider ($p)")
        .orElse(
          dataProviders
            .find(p => conf.excludedDataProviders.exists(v => Text.lower(p).contains(Text.lower(v.plain))))
            .map(p => s"an excluded data provider ($p)")
        )
      val url = row.languages("rights").headOption
      val licence = url.map(u => licences.readUrl(Licence.of(u)))
      val short = licence.fold("Unknown")(read =>
        read.family.plain match
          case "cc0"           => "CC0"
          case "public-domain" => "Public Domain Mark"
          case _               =>
            val parts = read.id.toVector.flatMap(_.plain.split("-").toVector)
            val (name, version) = parts.span(p => !p.headOption.exists(_.isDigit))
            ((if name.headOption.contains("CC") then Vector("CC " + name.drop(1).mkString("-")) else name) ++ version)
              .mkString(" ")
      )
      MediaItem(
        MediaItem.Key.of(id.stripPrefix("/")),
        MediaItem.Title.of(title),
        MediaItem.PageUrl.of(conf.page.plain.replace("{id}", id.stripPrefix("/"))),
        source.map(s => MediaItem.ImageUrl.of(thumbnail(s, 400, conf))),
        MediaRecord.stated(
          url = url,
          author = author,
          (Vector(Some(title), author, dataProviders.headOption).flatten ++ Vector("via Europeana", short))
            .mkString(", "),
          licences
        ),
        thumbUrl = source.map(s => MediaItem.ThumbUrl.of(thumbnail(s, 200, conf))),
        originalUrl = shown.map(MediaItem.OriginalUrl.of),
        geography = MediaRecord.geography(
          spatial.filterNot(_.startsWith("http")).map("dcterms:spatial" -> _) ++ (row.languages("edmPlaceLabel") ++ row
            .languages("edmPlaceLabelLangAware")).distinct.map("edm:Place" -> _)
        ),
        period = MediaRecord.period(years.minOption, years.maxOption),
        ids =
          (spatial.filter(_.startsWith("http")) ++ row.languages("edmPlace")).flatMap(MediaRecord.gazetteer).distinct,
        withheld = excluded.map(MediaItem.Withheld.of)
      )
    }

  def complete(
      json: Json,
      item: MediaItem,
      conf: MediaSettings,
      licences: LicenceReader
  ): Either[Plugin.Failure, MediaItem] =
    val row = MediaRecord(json)
    val obj = row.at("object")
    val excluded = obj
      .rows("proxies")
      .flatMap(_.languages("dcType"))
      .exists(t =>
        conf.excludedTypes
          .exists(v => Text.lower(v.plain).filter(_.isLetterOrDigit) == Text.lower(t).filter(_.isLetterOrDigit))
      )
    if row.flag("success").contains(false) then Left(MediaRecord.garbled)
    else if excluded then Left(MediaRecord.refused("an excluded type"))
    else
      for
        agg <- obj.rows("aggregations").headOption.toRight(MediaRecord.missing("aggregations"))
        rights <- item.rights
        shown = agg.languages("edmIsShownBy").headOption
        resource = agg.rows("webResources").find(r => shown.isDefined && r.text("about") == shown)
        stated <- resource
          .flatMap(_.languages("webResourceEdmRights").headOption)
          .orElse(agg.languages("edmRights").headOption)
          .toRight(MediaRecord.refused("no licence stated"))
        _ <- Either.cond(
          licences.readUrl(Licence.of(stated)).id.exists(id => licences.readUrl(rights.licence).id.contains(id)),
          (),
          MediaRecord.refused("the full record's licence differs from the search's")
        )
      yield item
        .into[MediaItem]
        .withFieldConst(_.originalUrl, shown.map(MediaItem.OriginalUrl.of).orElse(item.originalUrl))
        .transform
