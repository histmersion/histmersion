package com.histmersion
package plugins.media

import plugin.api.{
  Http,
  Json,
  Licence,
  LicenceReader,
  MediaCompleted,
  MediaFound,
  MediaItem,
  MediaRendition,
  MediaRights,
  Plugin,
  Text
}
import upstreams.media.MediaText

import io.scalaland.chimney.dsl.*

import scala.language.experimental.captureChecking

final class Commons(conf: WikidataSettings, licences: LicenceReader):
  def files(
      titles: Vector[MediaItem.Key],
      width: Int,
      metadata: Boolean,
      http: Http^
  ): (Map[MediaItem.Key, Either[Plugin.Failure, MediaItem]], Vector[MediaFound.Failed]) =
    val answers: Vector[
      (Vector[MediaItem.Key], Either[Plugin.Failure, Map[MediaItem.Key, Either[Plugin.Failure, MediaItem]]])
    ] = titles.distinct.grouped(conf.commonsBatch.plain.toInt.max(1)).toVector.map { batch =>
      val meta = if metadata then "|extmetadata" else ""
      val fields = if metadata then
        s"&iiextmetadatafilter=${Text.form("LicenseShortName|License|LicenseUrl|Artist|Credit|Attribution|AttributionRequired|Copyrighted|NonFree|UsageTerms|Restrictions|ObjectName")}&iiextmetadatalanguage=en"
      else ""
      val lag = if conf.commonsMaxlag.plain > 0 then s"&maxlag=${conf.commonsMaxlag.plain}" else ""
      val url = Http.Url.of(
        s"${conf.commons.plain}?action=query&format=json&formatversion=2&prop=imageinfo&iiprop=${Text.form("url|size|mime" + meta)}&iiurlwidth=$width$fields&titles=${Text.form(batch.map(_.plain).mkString("|"))}$lag"
      )
      batch -> MediaRecord.get(http, url).flatMap(Commons.records(_, licences, thumbnails = !metadata))
    }
    (
      answers.flatMap(_._2.toOption.toVector.flatMap(_.toVector)).toMap,
      answers.collect { case (batch, Left(problem)) =>
        MediaFound.Failed(
          MediaFound.Failed.About.of(s"Commons ${batch.headOption.map(_.plain).getOrElse("batch")}…"),
          problem
        )
      }
    )

  def items(titles: Vector[MediaItem.Key], http: Http^): (Map[MediaItem.Key, MediaItem], Vector[MediaFound.Failed]) =
    val (answers, failed) = files(titles, conf.display.plain.toInt, true, http)
    (
      titles
        .map(t =>
          t -> answers
            .get(t)
            .flatMap(_.toOption)
            .getOrElse(Commons.absent(t, answers.get(t).flatMap(_.left.toOption).getOrElse(Plugin.Failure.NotFound)))
        )
        .toMap,
      failed
    )

  def thumbnails(items: Vector[MediaItem], http: Http^): MediaCompleted =
    val (answers, failed) = files(items.map(_.key), conf.thumb.plain.toInt, false, http)
    MediaCompleted(
      items.flatMap { item =>
        answers.get(item.key).flatMap(_.toOption).map { answer =>
          item.key -> item
            .into[MediaItem]
            .withFieldConst(_.thumbUrl, answer.thumbUrl)
            .withFieldConst(
              _.rendition,
              item.rendition.map(r =>
                r.into[MediaRendition]
                  .withFieldConst(
                    _.thumbWidth,
                    answer.rendition.flatMap(_.thumbWidth)
                  )
                  .withFieldConst(
                    _.thumbHeight,
                    answer.rendition.flatMap(_.thumbHeight)
                  )
                  .transform
              )
            )
            .transform
        }
      }.toMap,
      failed
    )

object Commons:
  def title(raw: String): MediaItem.Key =
    val cleaned = raw.trim.stripPrefix("File:").stripPrefix("file:").replace('_', ' ').replaceAll("\\s+", " ").trim
    MediaItem.Key.of(cleaned.headOption.fold("")(head => "File:" + head.toUpper + cleaned.drop(1)))

  def absent(key: MediaItem.Key, failure: Plugin.Failure): MediaItem =
    MediaItem(key, MediaItem.Title.of(key.plain.stripPrefix("File:")), MediaItem.PageUrl(""), None, Left(failure))

  def records(
      json: Json,
      licences: LicenceReader,
      thumbnails: Boolean = false
  ): Either[Plugin.Failure, Map[MediaItem.Key, Either[Plugin.Failure, MediaItem]]] =
    val root = MediaRecord(json)
    if root.field("error").isDefined then Left(MediaRecord.garbled)
    else
      val query = root.at("query")
      val aliases = query
        .rows("normalized")
        .flatMap(r => for a <- r.text("from"); b <- r.text("to") yield b -> a)
        .groupMap(_._1)(_._2)
      Right(
        query
          .rows("pages")
          .flatMap { row =>
            row.text("title").toVector.flatMap { name =>
              val key = MediaItem.Key.of(name)
              val answer =
                if row.field("missing").isDefined || row.field("invalid").isDefined then Left(Plugin.Failure.NotFound)
                else
                  row
                    .array("imageinfo")
                    .flatMap(_.headOption)
                    .toRight(Plugin.Failure.NotFound)
                    .flatMap(record(_, key, licences, thumbnails))
              (Vector(name) ++ aliases.getOrElse(name, Vector.empty)).map(n => MediaItem.Key.of(n) -> answer)
            }
          }
          .toMap
      )

  def record(
      json: Json,
      key: MediaItem.Key,
      licences: LicenceReader,
      thumbnails: Boolean = false
  ): Either[Plugin.Failure, MediaItem] =
    val row = MediaRecord(json)
    val metadata = row.at("extmetadata")
    def raw(field: String): Option[String] = metadata
      .at(field)
      .field("value")
      .flatMap(value => value.asString.orElse(value.asLong.map(_.toString)).orElse(value.asBoolean.map(_.toString)))
      .map(_.trim)
      .filter(_.nonEmpty)
    def plain(field: String): Option[String] =
      raw(field).map(v => MediaText.Html.plain(MediaText.Html.of(v), MediaText.Limit(300)).plain).filter(_.nonEmpty)
    def untracked(url: String): String = MediaText.Url.stripTracking(MediaText.Url.of(url)).plain
    for
      original <- row.text("url").toRight(MediaRecord.missing("url"))
      page <- row.text("descriptionurl").toRight(MediaRecord.missing("descriptionurl"))
    yield
      val licence = licences.readFirst((raw("License").toVector ++ plain("LicenseShortName")).map(Licence.of))
      val author = plain("Attribution").orElse(plain("Artist"))
      val required = raw("AttributionRequired").exists(
        _.equalsIgnoreCase("true")
      ) || licence.attribution == Licence.Read.Attribution.Required
      val refusal =
        if raw("NonFree").exists(_.equalsIgnoreCase("true")) then Some("marked non-free on Commons")
        else if licence.id.isEmpty then Some("no licence stated")
        else if licence.family.plain == "unknown" then
          Some(s"licence not recognised (${licence.id.map(_.plain).mkString})")
        else if licence.family.plain == "all-rights-reserved" then Some("all rights reserved")
        else if required && author.isEmpty then Some("no author to credit")
        else None
      val name = plain("LicenseShortName").orElse(licence.id.map(_.plain)).getOrElse("Unknown")
      val rights = MediaRights(
        licence.id.getOrElse(Licence("")),
        raw("LicenseUrl").map(u => MediaRights.Url.of(if u.startsWith("//") then "https:" + u else u)),
        author.map(MediaRights.Author.of),
        MediaRights.Credit.of(if refusal.isDefined then ""
        else (author.toVector ++ Vector(name, "via Wikimedia Commons")).mkString(", "))
      )
      val thumb = row.text("thumburl")
      MediaItem(
        key,
        MediaItem.Title.of(key.plain.stripPrefix("File:")),
        MediaItem.PageUrl.of(page),
        Some(MediaItem.ImageUrl.of(untracked(thumb.getOrElse(original)))),
        Right(rights),
        thumbUrl = thumb.filter(_ => thumbnails).map(u => MediaItem.ThumbUrl.of(untracked(u))),
        originalUrl = Some(MediaItem.OriginalUrl.of(untracked(original))),
        withheld = refusal.map(MediaItem.Withheld.of),
        rendition = Some(
          MediaRendition(
            MediaRendition.Mime.of(row.text("mime").getOrElse("application/octet-stream")),
            row
              .long("thumbwidth")
              .orElse(row.long("width"))
              .filter(_.isValidInt)
              .map(w => MediaRendition.Width.of(w.toInt)),
            row
              .long("thumbheight")
              .orElse(row.long("height"))
              .filter(_.isValidInt)
              .map(h => MediaRendition.Height.of(h.toInt)),
            bytes = Option.when(thumb.isEmpty)(row.long("size").map(MediaRendition.Bytes.of)).flatten,
            thumbWidth = row
              .long("thumbwidth")
              .filter(n => thumbnails && n.isValidInt)
              .map(w => MediaRendition.ThumbWidth.of(w.toInt)),
            thumbHeight = row
              .long("thumbheight")
              .filter(n => thumbnails && n.isValidInt)
              .map(h => MediaRendition.ThumbHeight.of(h.toInt))
          )
        )
      )
