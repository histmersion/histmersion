package com.histmersion
package plugins.media

import plugin.api.{Http, Json, MediaCollection, MediaItem, MediaPlace, Plugin, Text}

import scala.language.experimental.captureChecking

final class ClevelandCollection(conf: MediaSettings) extends MuseumCollection(conf):
  def title: MediaCollection.Title = MediaCollection.Title("Cleveland Museum of Art objects")
  override def description: MediaCollection.Description = MediaCollection.Description(
    "The Cleveland Museum of Art (CC0, share_license_status) — Open Access objects only (as the record itself says), tied to a place on the map when the object's most specific place field names it (and no other) and its dates overlap the place's; --dry-run lists the matches with their reasons"
  )
  def search(place: MediaPlace, http: Http^): Either[Plugin.Failure, Vector[Either[Plugin.Failure, MediaItem]]] =
    check.flatMap(_ =>
      MediaRecord
        .get(
          http,
          Http.Url.of(
            s"${conf.api.plain.stripSuffix("/")}/artworks/?q=${Text.form(place.label.plain)}&cc0=1&has_image=1&limit=${conf.candidates.plain.max(1)}&fields=id,accession_number,title,share_license_status,find_spot,culture,creation_date_earliest,creation_date_latest,url,images,creditline,creators,tombstone"
          )
        )
        .flatMap(json => MediaRecord(json).array("data").toRight(MediaRecord.missing("data")))
        .map(_.map(ClevelandCollection.record(_, conf)))
    )

object ClevelandCollection:
  def record(json: Json, conf: MediaSettings): Either[Plugin.Failure, MediaItem] =
    val row = MediaRecord(json)
    row.text("accession_number").orElse(row.text("id")).toRight(MediaRecord.missing("accession_number")).map { key =>
      val title = row.text("title").getOrElse(key)
      val author = row.rows("creators").headOption.flatMap(_.text("description"))
      val credit = (Vector(Some(title), author).flatten ++ Vector("The Cleveland Museum of Art") ++ row.text(
        "creditline"
      ) :+ "CC0").mkString(", ")
      val images = row.at("images")
      MediaItem(
        MediaItem.Key.of(key),
        MediaItem.Title.of(title),
        MediaItem.PageUrl.of(row.text("url").getOrElse(conf.page.plain.replace("{id}", key))),
        images.at("web").text("url").map(MediaItem.ImageUrl.of),
        Either.cond(
          row.text("share_license_status").exists(_.equalsIgnoreCase("CC0")),
          MediaRecord.cc0(author, credit, conf.licenceUrl),
          MediaRecord.notOpen("share_license_status", row.text("share_license_status"))
        ),
        originalUrl =
          images.at("print").text("url").orElse(images.at("full").text("url")).map(MediaItem.OriginalUrl.of),
        geography = MediaRecord
          .geography(row.text("find_spot").toVector.map("find_spot" -> _) ++ row.texts("culture").map("culture" -> _)),
        period = MediaRecord.period(row.long("creation_date_earliest"), row.long("creation_date_latest"))
      )
    }
