package com.histmersion
package plugins.media

import plugin.api.{
  Http,
  Json,
  Licence,
  MediaCollection,
  MediaItem,
  MediaMatchRule,
  MediaPlace,
  MediaRights,
  Plugin,
  Text,
  Year
}
import upstreams.media.MapDates

import scala.language.experimental.captureChecking

final class LocCollection(conf: MediaSettings) extends MuseumCollection(conf):
  def title: MediaCollection.Title = MediaCollection.Title("Library of Congress maps")
  override def description: MediaCollection.Description = MediaCollection.Description(
    "Historical maps from the Library of Congress, Geography and Map Division: public domain only (rights 'No known restrictions' and dated by media.loc.max-year), linked as role map to the places their locations name"
  )
  override def role: MediaItem.Role = MediaItem.Role("map")
  override def matchRule: MediaMatchRule = MediaMatchRule.Map(Year.of(conf.maxYear.plain.toInt))
  def search(place: MediaPlace, http: Http^): Either[Plugin.Failure, Vector[Either[Plugin.Failure, MediaItem]]] =
    check
      .flatMap(_ =>
        MediaRecord
          .get(
            http,
            Http.Url.of(
              s"${conf.api.plain.stripSuffix("/")}/maps/?q=${Text.form(place.label.plain)}&fo=json&c=${conf.candidates.plain.max(1)}&fa=${Text.form("partof:geography and map division")}"
            )
          )
          .flatMap(json => MediaRecord(json).array("results").toRight(MediaRecord.missing("results")))
          .map(rows =>
            rows
              .flatMap { json =>
                val row = MediaRecord(json)
                row.text("id").flatMap(LocCollection.id).orElse(row.text("url").flatMap(LocCollection.id))
              }
              .distinct
              .take(conf.candidates.plain.toInt)
          )
      )
      .map { ids =>
        ids.foldLeft(Vector.empty[Either[Plugin.Failure, MediaItem]]) { (answers, id) =>
          if answers.lastOption.exists(_.left.toOption.exists {
              case Plugin.Failure.Refused(_) => true
              case Plugin.Failure.Unreachable | Plugin.Failure.RateLimited(_, _) | Plugin.Failure.NotFound |
                  Plugin.Failure.Invalid(_) | Plugin.Failure.Broken(_) | Plugin.Failure.Unreadable(_) =>
                false
            })
          then answers
          else
            answers :+ MediaRecord
              .get(http, Http.Url.of(s"${conf.api.plain.stripSuffix("/")}/item/${Text.form(id)}/?fo=json"))
              .flatMap(LocCollection.record(_, conf))
        }
      }

object LocCollection:
  def id(url: String): Option[String] =
    url.split("/item/", 2).toVector match
      case Vector(_, suffix) =>
        suffix.takeWhile(c => c != '/' && c != '?' && c != '#') match
          case ""    => None
          case value => Some(value)
      case _ => None

  def record(json: Json, conf: MediaSettings): Either[Plugin.Failure, MediaItem] =
    val document = MediaRecord(json)
    val row = document.at("item")
    row
      .text("id")
      .flatMap(id)
      .orElse(row.text("url").flatMap(id))
      .orElse(row.text("library_of_congress_control_number"))
      .toRight(MediaRecord.missing("item.id"))
      .map { key =>
        val title = row.text("title").getOrElse(key)
        val files = document
          .rows("resources")
          .headOption
          .toVector
          .flatMap(_.array("files").toVector.flatten)
          .flatMap(_.asArray.toVector.flatten)
          .map(MediaRecord(_))
          .flatMap { file =>
            file
              .text("url")
              .filter(u =>
                file.text("mimetype").exists(_.equalsIgnoreCase("image/jpeg")) || Text.lower(u).contains(".jpg")
              )
              .map(_ -> file.long("width").getOrElse(0L))
          }
        val display =
          files.filter(_._2 <= conf.display.plain).sortBy(-_._2).headOption.orElse(files.sortBy(_._2).headOption)
        val author = row.texts("contributor_names").headOption.orElse(row.texts("creator").headOption)
        val period = row
          .text("date")
          .orElse(row.texts("dates").headOption)
          .flatMap(date => MapDates.Phrase.period(MapDates.Phrase.of(date)))
        val rights =
          if !Text
              .lower((row.texts("rights_advisory") ++ row.texts("rights")).mkString(" "))
              .contains("no known restrictions")
          then Left(MediaRecord.refused("rights_advisory is not No known restrictions"))
          else
            period match
              case None                                                => Left(MediaRecord.refused("no date"))
              case Some(dated) if dated.end.plain > conf.maxYear.plain =>
                Left(MediaRecord.refused(s"made after ${conf.maxYear.plain} (may be in copyright)"))
              case Some(_) =>
                Right(
                  MediaRights(
                    Licence("public-domain"),
                    Some(MediaRights.Url.of(conf.licenceUrl.plain)),
                    author.map(MediaRights.Author.of),
                    MediaRights.Credit.of(
                      (Vector(title) ++ author :+ "Library of Congress, Geography and Map Division").mkString(", ")
                    )
                  )
                )
        MediaItem(
          MediaItem.Key.of(key),
          MediaItem.Title.of(title),
          MediaItem.PageUrl.of(s"${conf.api.plain.stripSuffix("/")}/item/$key/"),
          display.map(f => MediaItem.ImageUrl.of(f._1)),
          rights,
          thumbUrl =
            files.filter(_._2 >= conf.thumb.plain).sortBy(_._2).headOption.map(f => MediaItem.ThumbUrl.of(f._1)),
          originalUrl = files.sortBy(-_._2).headOption.map(f => MediaItem.OriginalUrl.of(f._1)),
          geography = MediaRecord.geography(row.texts("location").map("location" -> _)),
          period = period
        )
      }
