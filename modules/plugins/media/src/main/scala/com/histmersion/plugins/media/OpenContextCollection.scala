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
  Text
}

import io.scalaland.chimney.dsl.*

import scala.language.experimental.captureChecking

final class OpenContextCollection(conf: MediaSettings, licences: LicenceReader) extends MuseumCollection(conf):
  def title: MediaCollection.Title = MediaCollection.Title("Open Context media")
  override def description: MediaCollection.Description = MediaCollection.Description(
    "Open Context's excavation media (photographs, drawings), each record under its own Creative Commons licence (read from the search record and again from the media item); tied to a place on the map by a shared Pleiades/GeoNames/Wikidata id, else by its site's name in its context path, and its dates; records flagged as related to human remains are not shown"
  )
  override def matchRule: MediaMatchRule = MediaMatchRule.PlaceIds(Set(MediaMatchRule.PlaceIds.Deeper("context")))
  def search(place: MediaPlace, http: Http^): Either[Plugin.Failure, Vector[Either[Plugin.Failure, MediaItem]]] =
    check.flatMap(_ =>
      MediaRecord
        .get(
          http,
          Http.Url.of(
            s"${conf.api.plain.stripSuffix("/")}/query/.json?type=media&cat=oc-gen-image&q=${Text.form(place.label.plain)}&rows=${conf.candidates.plain.max(1)}&attributes=${Text.form("dc-terms-license,dc-terms-spatial,dc-terms-creator,dc-terms-subject")}&add-attribute-uris=1&response=${Text.form("metadata,uri-meta")}"
          )
        )
        .flatMap { json =>
          val row = MediaRecord(json)
          row
            .array("oc-api:has-results")
            .orElse(Option.when(row.long("totalResults").isDefined)(Vector.empty))
            .toRight(MediaRecord.missing("results"))
        }
        .map(_.map(OpenContextCollection.record(_, conf, licences)))
    )

  override def complete(item: MediaItem, http: Http^): Either[Plugin.Failure, MediaItem] =
    check
      .flatMap(_ =>
        MediaRecord
          .get(http, Http.Url.of(s"${conf.api.plain.stripSuffix("/")}/media/${Text.form(item.key.plain)}.json"))
      )
      .flatMap(OpenContextCollection.complete(_, item, licences))

object OpenContextCollection:
  def record(json: Json, conf: MediaSettings, licences: LicenceReader): Either[Plugin.Failure, MediaItem] =
    val row = MediaRecord(json)
    val uuid = row
      .text("uri")
      .orElse(row.text("href"))
      .flatMap(_.split("/media/", 2).lastOption)
      .filter(_.matches("[0-9a-fA-F-]{36}/?"))
      .map(s => Text.lower(s.stripSuffix("/")))
    uuid.toRight(MediaRecord.missing("media")).map { key =>
      val title = row.text("label").getOrElse(key)
      val context = row.text("context label").getOrElse("")
      val creators = row.texts("Creator")
      val licence = row.texts("License [URI]").headOption
      val label = row.texts("License").headOption.getOrElse("")
      val short = "\\(([^()]+)\\)\\s*$".r
        .findFirstMatchIn(label)
        .flatMap(m => Option(m.group(1)))
        .getOrElse(
          if label.nonEmpty then label
          else licence.flatMap(u => licences.readUrl(Licence.of(u)).id).map(_.plain).mkString
        )
      val who = if creators.isEmpty then ""
      else
        creators.mkString(", ") + row
          .text("published")
          .map(_.take(4))
          .filter(_.matches("[0-9]{4}"))
          .fold("")(y => s" ($y)") + ". "
      val credit = (Vector(who + s"\"$title${if context.nonEmpty then s" from $context" else ""}\".") ++ row
        .text("project label")
        .map(p => s"In $p.") ++ Vector("Open Context.") ++ row.text("citation uri").map(_ + ".") :+ short).mkString(" ")
      val segments = context.split("/").toVector.map(_.trim).filter(_.nonEmpty)
      val geography = segments.drop(2).filterNot(unit).reverse.map("context" -> _) ++ segments
        .take(2)
        .reverse
        .map("region" -> _) ++ row.texts("Spatial Coverage").map("dc-terms:spatial" -> _)
      val thumb = row.text("thumbnail").filter(_ => row.text("item category").forall(_.equalsIgnoreCase("Image media")))
      MediaItem(
        MediaItem.Key.of(key),
        MediaItem.Title.of(title),
        MediaItem.PageUrl.of(row.text("href").getOrElse(conf.page.plain.replace("{id}", key))),
        thumb.map(MediaItem.ImageUrl.of),
        MediaRecord.stated(licence, Option.when(creators.nonEmpty)(creators.mkString(", ")), credit, licences),
        thumbUrl = thumb.map(MediaItem.ThumbUrl.of),
        geography = MediaRecord.geography(geography),
        period = MediaRecord.period(row.number("early bce/ce"), row.number("late bce/ce")),
        ids = row.texts("Spatial Coverage [URI]").flatMap(MediaRecord.gazetteer).distinct,
        withheld = Option.when(
          row
            .flag("oc-api:human-remains-related")
            .contains(true) || row.texts("Subject").exists(s => Text.lower(s).contains("human remains"))
        )(MediaItem.Withheld("human remains (Open Context flags them; not shown)"))
      )
    }

  private def unit(segment: String): Boolean =
    val words = Set(
      "trench",
      "locus",
      "loci",
      "area",
      "square",
      "unit",
      "lot",
      "feature",
      "seq",
      "sequence",
      "operation",
      "op",
      "context",
      "room",
      "level",
      "phase",
      "stratum",
      "basket",
      "bag",
      "field",
      "sector",
      "zone",
      "quadrant",
      "sondage",
      "grid",
      "pit",
      "test",
      "find",
      "object",
      "sample",
      "layer",
      "pottery",
      "coin",
      "bone",
      "survey",
      "surface",
      "stray"
    )
    segment.exists(_.isDigit) || segment.length <= 2 || segment
      .matches("[IVXLCDM]+") || segment.split("\\s+").headOption.exists(s => words(Text.lower(s).stripSuffix(".")))

  def complete(json: Json, item: MediaItem, licences: LicenceReader): Either[Plugin.Failure, MediaItem] =
    val row = MediaRecord(json)
    val files = row.rows("oc-gen:has-files").flatMap(r => for t <- r.text("type"); u <- r.text("id") yield t -> u).toMap
    val stated = row.rows("dc-terms:license").flatMap(_.text("id")).headOption
    if row.text("category").exists(_ != "oc-gen:image") then Left(MediaRecord.refused("no image"))
    else if row.rows("dc-terms:subject").flatMap(_.text("label")).exists(s => Text.lower(s).contains("human remains"))
    then Left(MediaRecord.refused("human remains (Open Context flags them; not shown)"))
    else
      for
        rights <- item.rights
        licence <- stated.toRight(MediaRecord.refused("no licence stated"))
        _ <- Either.cond(
          licences.readUrl(Licence.of(licence)).id.exists(id => licences.readUrl(rights.licence).id.contains(id)),
          (),
          MediaRecord.refused("the media item's licence differs from the search's")
        )
        preview <- files
          .get("oc-gen:preview")
          .orElse(files.get("oc-gen:thumbnail"))
          .toRight(MediaRecord.missing("oc-gen:preview"))
      yield item
        .into[MediaItem]
        .withFieldConst(_.imageUrl, Some(MediaItem.ImageUrl.of(preview)))
        .withFieldConst(_.thumbUrl, files.get("oc-gen:thumbnail").map(MediaItem.ThumbUrl.of).orElse(item.thumbUrl))
        .withFieldConst(
          _.originalUrl,
          files.get("oc-gen:fullfile").orElse(files.get("oc-gen:ia-fullfille")).map(MediaItem.OriginalUrl.of)
        )
        .transform
