package com.histmersion
package plugins.media

import plugin.api.{Http, Json, MediaCollection, MediaItem, MediaPlace, Plugin, Text}

import scala.language.experimental.captureChecking

final class ArtInstituteCollection(conf: MediaSettings) extends MuseumCollection(conf):
  def title: MediaCollection.Title = MediaCollection.Title("Art Institute of Chicago objects")
  override def description: MediaCollection.Description = MediaCollection.Description(
    "The Art Institute of Chicago (CC0, is_public_domain; IIIF images) — Open Access objects only (as the record itself says), tied to a place on the map when the object's most specific place field names it (and no other) and its dates overlap the place's; --dry-run lists the matches with their reasons"
  )
  def search(place: MediaPlace, http: Http^): Either[Plugin.Failure, Vector[Either[Plugin.Failure, MediaItem]]] =
    check.flatMap(_ =>
      MediaRecord
        .get(
          http,
          Http.Url.of(
            s"${conf.api.plain.stripSuffix("/")}/artworks/search?q=${Text.form(place.label.plain)}&limit=${conf.candidates.plain.max(1)}&fields=id,title,is_public_domain,image_id,place_of_origin,date_start,date_end,artist_title,credit_line"
          )
        )
        .flatMap(json => MediaRecord(json).array("data").toRight(MediaRecord.missing("data")))
        .map(_.map(ArtInstituteCollection.record(_, conf)))
    )

object ArtInstituteCollection:
  def record(json: Json, conf: MediaSettings): Either[Plugin.Failure, MediaItem] =
    val row = MediaRecord(json)
    row.long("id").toRight(MediaRecord.missing("id")).map { id =>
      val title = row.text("title").getOrElse(s"Artwork $id")
      val author = row.text("artist_title")
      val image = row.text("image_id").map(i => s"${conf.images.plain.stripSuffix("/")}/${Text.form(i)}/full/")
      MediaItem(
        MediaItem.Key.of(id.toString),
        MediaItem.Title.of(title),
        MediaItem.PageUrl.of(conf.page.plain.replace("{id}", id.toString)),
        image.map(i => MediaItem.ImageUrl.of(s"$i${conf.display.plain.max(1)},/0/default.jpg")),
        Either.cond(
          row.flag("is_public_domain").contains(true),
          MediaRecord.cc0(
            author,
            (Vector(Some(title), author).flatten ++ Vector("The Art Institute of Chicago", "CC0")).mkString(", "),
            conf.licenceUrl
          ),
          MediaRecord.notOpen("is_public_domain", row.flag("is_public_domain").map(_.toString))
        ),
        thumbUrl = image.map(i => MediaItem.ThumbUrl.of(s"$i${conf.thumb.plain.max(1)},/0/default.jpg")),
        originalUrl = image.map(i => MediaItem.OriginalUrl.of(s"${i}full/0/default.jpg")),
        geography = MediaRecord.geography(row.text("place_of_origin").toVector.map("place_of_origin" -> _)),
        period = MediaRecord.period(first = row.long("date_start"), last = row.long("date_end"))
      )
    }
