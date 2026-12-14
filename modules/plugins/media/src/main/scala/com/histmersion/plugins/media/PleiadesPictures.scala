package com.histmersion
package plugins.media

import plugin.api.{
  Http,
  Json,
  MediaCollection,
  MediaCompleted,
  MediaEvent,
  MediaFound,
  MediaItem,
  MediaMatchRule,
  MediaPlace,
  MediaTarget,
  MediaUse,
  Plugin,
  Text,
  Uri
}

import scala.language.experimental.captureChecking

final class PleiadesPictures(conf: MediaSettings, commons: Commons) extends MuseumCollection(conf):
  def title: MediaCollection.Title = MediaCollection.Title("Pleiades-linked pictures")
  override def description: MediaCollection.Description = MediaCollection.Description(
    "Wikimedia Commons files that Pleiades place records link, for the places on the map that carry a Pleiades id (matched by that id, no name matching); licence read from Commons; links to Flickr (needs a key), Commons categories and other sites are counted, not taken"
  )
  override def role: MediaItem.Role = MediaItem.Role("image")
  override def matchRule: MediaMatchRule = MediaMatchRule.Own
  override def placesCarrying: Option[MediaCollection.PlacesCarrying] = Some(MediaCollection.PlacesCarrying("pleiades"))
  def search(place: MediaPlace, http: Http^): Either[Plugin.Failure, Vector[Either[Plugin.Failure, MediaItem]]] =
    val _ = (place, http)
    Left(MediaRecord.refused("the Pleiades pictures are found for a batch of places"))

  override def searchTargets(places: Vector[MediaPlace], events: Vector[MediaEvent], http: Http^): MediaFound =
    val _ = events
    def target(place: MediaPlace): MediaTarget.Id =
      MediaTarget.Id(MediaTarget.Places, MediaTarget.Id.Value.of(place.id.plain))
    val answers = places.map { place =>
      val ids = place.ids.collect { case (scheme, id) if scheme.plain == "pleiades" => id }
      place -> ids.map(id =>
        id -> check
          .flatMap(_ =>
            MediaRecord.get(http, Http.Url.of(s"${conf.api.plain.stripSuffix("/")}/places/${Text.form(id.plain)}/json"))
          )
          .flatMap(PleiadesPictures.links)
      )
    }
    val selected = answers.filter((_, responses) => responses.forall(_._2.isRight)).flatMap { (place, responses) =>
      responses
        .flatMap((id, answer) =>
          answer.toOption.toVector.flatten.collect { case (citation, Right(file)) =>
            (id, citation, file)
          }
        )
        .distinctBy(_._3)
        .take(conf.perPlace.plain.toInt)
        .zipWithIndex
        .map { case ((id, citation, file), rank) =>
          (place, file, rank, s"Pleiades place ${id.plain} links it ($citation)")
        }
    }
    val (files, judged) = commons.items(selected.map(_._2).distinct, http)
    MediaFound(
      uses = selected.flatMap { (place, file, rank, basis) =>
        files
          .get(file)
          .map(item =>
            MediaUse(
              target(place),
              item,
              MediaUse.Rank.of(rank),
              basis = Some(MediaUse.Basis.of(basis)),
              note = Some(MediaUse.Note.of(basis))
            )
          )
      },
      asked = places.map(target),
      unanswered = answers.collect { case (place, responses) if responses.exists(_._2.isLeft) => target(place) }.toSet,
      read = MediaFound.Read.of(answers.map(_._2.count(_._2.isRight)).sum),
      failed = answers.flatMap { (place, responses) =>
        if responses.isEmpty then
          Vector(MediaFound.Failed(MediaFound.Failed.About.of(place.id.plain), MediaRecord.missing("Pleiades id")))
        else
          responses.collect { case (_, Left(problem)) =>
            MediaFound.Failed(MediaFound.Failed.About.of(place.id.plain), problem)
          }
      } ++ judged,
      notTaken = answers.flatMap(_._2.flatMap(_._2.toOption.toVector.flatten.collect { case (_, Left(why)) =>
        MediaFound.NotTaken.of(why)
      }))
    )

  override def completeAll(items: Vector[MediaItem], http: Http^): MediaCompleted = commons.thumbnails(items, http)

object PleiadesPictures:
  def classify(url: String): Option[Either[String, MediaItem.Key]] =
    val value = url.trim.stripPrefix("=")
    val lower = Text.lower(value)
    val host = Uri.parse(value.replace(" ", "%20")).flatMap(_.host).map(Text.lower).map(_.stripPrefix("www."))
    def on(domain: String): Boolean = host.exists(h => h == domain || h.endsWith("." + domain))
    def decoded(name: String): MediaItem.Key = Commons.title(Text.decodeForm(name.replace("+", "%2B")).getOrElse(name))
    if on("wikimedia.org") || on("wikipedia.org") then
      if host.contains("upload.wikimedia.org") then
        val path = value.takeWhile(c => c != '?' && c != '#').split("/").toVector.dropWhile(_ != "commons").drop(1)
        val name = if path.headOption.contains("thumb") then path.lift(3) else path.lift(2)
        Some(name.map(decoded).filter(_.plain.nonEmpty).toRight("an unreadable Commons file URL"))
      else
        val found = "(?:^|/|#/media/)(?:File|Datei|Fichier|Archivo|Image):([^?#]+)".r
          .findFirstMatchIn(value)
          .flatMap(m => Option(m.group(1)))
        found
          .map(n => Right(decoded(n)))
          .orElse(Option.when(lower.contains("category:"))(Left("a Commons category, not a file")))
    else if on("flickr.com") || on("staticflickr.com") then Some(Left("on Flickr (its API needs a key)"))
    else if lower.takeWhile(c => c != '?' && c != '#').matches(".*\\.(jpe?g|png|gif|tiff?|webp)$") || Vector(
        "geograph.org.uk/photo",
        "panoramio.com/photo",
        "/photos/",
        "/image/",
        "iiif"
      ).exists(lower.contains)
    then Some(Left(s"a picture on ${host.getOrElse("another site")} (no documented keyless licence API)"))
    else None

  def links(json: Json): Either[Plugin.Failure, Vector[(String, Either[String, MediaItem.Key])]] =
    MediaRecord(json).array("references").toRight(MediaRecord.missing("references")).map { rows =>
      rows
        .map(MediaRecord(_))
        .flatMap { row =>
          val citation =
            row.text("type").orElse(row.text("citationTypeURI").flatMap(_.split("/").lastOption)).getOrElse("reference")
          (row.text("accessURI").toVector ++ row.text("alternateURI"))
            .flatMap(url => classify(url).map(result => (url.trim, citation, result)))
        }
        .distinctBy(_._1)
        .map((_, citation, result) => citation -> result)
    }
