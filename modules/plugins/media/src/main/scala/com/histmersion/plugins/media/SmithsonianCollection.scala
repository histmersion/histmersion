package com.histmersion
package plugins.media

import plugin.api.{Http, Json, MediaCollection, MediaItem, MediaPlace, Plugin, Text}
import upstreams.media.FreeTextDates

import scala.language.experimental.captureChecking

final class SmithsonianCollection(conf: MediaSettings) extends MuseumCollection(conf):
  def title: MediaCollection.Title = MediaCollection.Title("Smithsonian Open Access objects")
  override def description: MediaCollection.Description = MediaCollection.Description.of(
    "Smithsonian Open Access objects whose image is itself CC0 (usage.access), tied to a place on the map when the object's most specific place field names it (and no other) and its dates overlap the place's; natural-history units' specimens and objects made after media.smithsonian.max-year are refused; needs an api.data.gov key (histmersion.plugins.media-smithsonian.api-key, a secret reference)" + (if conf.key.isEmpty
                                                                                                                                                                                                                                                                                                                                                                                                                   then
                                                                                                                                                                                                                                                                                                                                                                                                                     " — NO KEY SET: not asked"
                                                                                                                                                                                                                                                                                                                                                                                                                   else
                                                                                                                                                                                                                                                                                                                                                                                                                     "")
  )
  override def check: Either[Plugin.Failure, Unit] = super.check.flatMap(_ =>
    conf.key.toRight(MediaRecord.refused("an api.data.gov key is required; set api-key")).map(_ => ())
  )
  def search(place: MediaPlace, http: Http^): Either[Plugin.Failure, Vector[Either[Plugin.Failure, MediaItem]]] =
    val units = conf.excludedProviders.map(_.plain.replaceAll("[^A-Za-z0-9_]", "")).filter(_.nonEmpty)
    val query =
      s"\"${place.label.plain.replace("\"", " ").trim}\" AND online_media_type:Images" + (if units.isEmpty then ""
                                                                                          else
                                                                                            units.mkString(
                                                                                              " AND NOT unit_code:(",
                                                                                              " OR ",
                                                                                              ")"
                                                                                            ))
    headers
      .flatMap(h =>
        MediaRecord.get(
          http,
          Http.Url.of(
            s"${conf.api.plain.stripSuffix("/")}/search?q=${Text.form(query)}&rows=${conf.candidates.plain.max(1).min(1000)}&type=edanmdm&row_group=objects"
          ),
          h
        )
      )
      .flatMap { json =>
        val response = MediaRecord(json).at("response")
        response
          .array("rows")
          .orElse(Option.when(response.long("rowCount").isDefined)(Vector.empty))
          .toRight(MediaRecord.missing("rows"))
      }
      .map(_.map(SmithsonianCollection.record(_, conf)))

object SmithsonianCollection:
  def record(json: Json, conf: MediaSettings): Either[Plugin.Failure, MediaItem] =
    val root = MediaRecord(json)
    val content = root.at("content")
    val fixed = content.at("descriptiveNonRepeating")
    val free = content.at("freetext")
    def labelled(field: String): Vector[(Option[String], String)] =
      free.rows(field).flatMap(r => r.text("content").map(r.text("label").map(Text.lower) -> _))
    fixed
      .text("record_ID")
      .orElse(root.text("url").flatMap(_.split(":", 2).lastOption))
      .orElse(root.text("id"))
      .toRight(MediaRecord.missing("id"))
      .map { key =>
        val title = root.text("title").orElse(fixed.at("title").text("content")).getOrElse(key)
        val author = labelled("name")
          .find((label, _) =>
            label.exists(
              Set(
                "artist",
                "maker",
                "creator",
                "author",
                "manufacturer",
                "photographer",
                "designer",
                "sculptor",
                "potter",
                "illustrator",
                "engraver"
              )
            )
          )
          .map(_._2)
        val media = fixed.at("online_media").rows("media").filter(_.text("type").forall(_.equalsIgnoreCase("Images")))
        val open = media.find(_.at("usage").text("access").exists(_.equalsIgnoreCase("CC0")))
        def image(label: String, fallback: String): Option[String] = open.flatMap(m =>
          m.rows("resources")
            .find(_.text("label").exists(_.equalsIgnoreCase(label)))
            .flatMap(_.text("url"))
            .orElse(m.text(fallback))
        )
        val places = labelled("place").flatMap((label, value) =>
          value.split(",").toVector.map(_.trim).filter(_.nonEmpty).map(label.getOrElse("place") -> _)
        )
        val levels = content
          .at("indexedStructured")
          .array("geoLocation")
          .toVector
          .flatten
          .flatMap { location =>
            location.asObject.toVector
              .flatMap(_.fields)
              .filter(_._1.matches("L[0-9]+"))
              .sortBy((k, _) => -k.drop(1).toInt)
              .flatMap { (k, j) =>
                val r = MediaRecord(j)
                r.text("content").map(Text.lower(r.text("type").getOrElse(k)) -> _)
              }
          }
        val credit = (Vector(Some(title), author, fixed.text("data_source")).flatten ++ Vector(
          "Smithsonian Institution"
        ) ++ labelled("creditLine").headOption.map(_._2) :+ "CC0").mkString(", ")
        val unit = fixed.text("unit_code").orElse(root.text("unitCode"))
        MediaItem(
          MediaItem.Key.of(key),
          MediaItem.Title.of(title),
          MediaItem.PageUrl.of(
            fixed
              .text("record_link")
              .orElse(fixed.text("guid"))
              .getOrElse(conf.page.plain.replace("{id}", root.text("url").getOrElse(s"edanmdm:$key")))
          ),
          image("Screen Image", "content").map(MediaItem.ImageUrl.of),
          Either.cond(
            open.isDefined,
            MediaRecord.cc0(author, credit, conf.licenceUrl),
            MediaRecord.refused("no image media item states CC0 in usage.access")
          ),
          thumbUrl = image("Thumbnail Image", "thumbnail").map(MediaItem.ThumbUrl.of),
          originalUrl = image("High-resolution JPEG", "content").map(MediaItem.OriginalUrl.of),
          geography = MediaRecord.geography((places ++ levels).distinctBy((_, value) => Text.lower(value))),
          period = labelled("date")
            .collect {
              case (Some(label), value)
                  if Set("date", "date made", "date created", "creation date", "production date", "object date")
                    .contains(label) =>
                value
            }
            .iterator
            .flatMap(value => FreeTextDates.Phrase.period(FreeTextDates.Phrase.of(value)))
            .nextOption(),
          withheld = unit
            .filter(u => conf.excludedProviders.exists(_.plain.equalsIgnoreCase(u)))
            .map(u => MediaItem.Withheld.of(s"an excluded unit ($u)"))
        )
      }
