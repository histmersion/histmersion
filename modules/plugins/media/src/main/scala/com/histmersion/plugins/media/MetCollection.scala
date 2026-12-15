package com.histmersion
package plugins.media

import plugin.api.{Http, Json, MediaCollection, MediaItem, MediaPlace, Plugin, Text}

import scala.language.experimental.captureChecking

final class MetCollection(conf: MediaSettings) extends MuseumCollection(conf):
  def title: MediaCollection.Title = MediaCollection.Title("Met objects")
  override def description: MediaCollection.Description = MediaCollection.Description(
    "The Metropolitan Museum of Art (CC0, isPublicDomain) — Open Access objects only (as the record itself says), tied to a place on the map when the object's most specific place field names it (and no other) and its dates overlap the place's; --dry-run lists the matches with their reasons"
  )
  def search(place: MediaPlace, http: Http^): Either[Plugin.Failure, Vector[Either[Plugin.Failure, MediaItem]]] =
    check.flatMap { _ =>
      val name = Text.form(place.label.plain)
      val base = conf.api.plain.stripSuffix("/")
      MediaRecord
        .get(
          http,
          Http.Url.of(
            s"$base/v1.1/search?hasImages=true&geoLocation=$name&q=$name&limit=${conf.candidates.plain.max(1)}"
          )
        )
        .flatMap(json =>
          val fields = MediaRecord(json)
          if fields.text("message").isDefined && fields.field("objectIDs").isEmpty then Left(MediaRecord.garbled)
          else Right(fields.array("objectIDs").getOrElse(Vector.empty).flatMap(_.asLong))
        )
        .map(
          _.take(conf.candidates.plain.toInt).map(id =>
            MediaRecord
              .get(http, Http.Url.of(s"$base/v1/objects/$id"))
              .left
              .map {
                case Plugin.Failure.Unreadable(reason) =>
                  Plugin.Failure.Unreadable(Plugin.Failure.Reason.of(s"object $id: ${reason.plain}"))
                case failure @ (Plugin.Failure.Unreachable | Plugin.Failure.RateLimited(_, _) |
                    Plugin.Failure.Refused(_) | Plugin.Failure.NotFound | Plugin.Failure.Invalid(_) |
                    Plugin.Failure.Broken(_)) =>
                  failure
              }
              .flatMap(MetCollection.record(_, conf))
          )
        )
    }

object MetCollection:
  def record(json: Json, conf: MediaSettings): Either[Plugin.Failure, MediaItem] =
    val row = MediaRecord(json)
    row.long("objectID").toRight(MediaRecord.missing("objectID")).map { id =>
      val title = row.text("title").orElse(row.text("objectName")).getOrElse(s"Object $id")
      val author = row.text("artistDisplayName")
      val rights = Either.cond(
        row.flag("isPublicDomain").contains(true),
        MediaRecord.cc0(
          author,
          (Vector(Some(title), author).flatten ++ Vector("The Metropolitan Museum of Art", "CC0")).mkString(", "),
          conf.licenceUrl
        ),
        MediaRecord.notOpen("isPublicDomain", row.flag("isPublicDomain").map(_.toString))
      )
      MediaItem(
        MediaItem.Key.of(id.toString),
        MediaItem.Title.of(title),
        MediaItem.PageUrl.of(row.text("objectURL").getOrElse(conf.page.plain.replace("{id}", id.toString))),
        row.text("primaryImageSmall").orElse(row.text("primaryImage")).map(MediaItem.ImageUrl.of),
        rights,
        originalUrl = row.text("primaryImage").map(MediaItem.OriginalUrl.of),
        geography = MediaRecord.geography(
          Vector("excavation", "locus", "locale", "city", "county", "state", "subregion", "region", "river", "country")
            .flatMap(k => row.text(k).map(k -> _))
        ),
        period = MediaRecord
          .period(
            row.long("objectBeginDate").map(MediaRecord.astronomical),
            row.long("objectEndDate").map(MediaRecord.astronomical)
          )
          .filterNot(p => p.start.plain == -1 && p.end.plain == -1)
      )
    }
