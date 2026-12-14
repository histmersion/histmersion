package com.histmersion
package plugins.media

import plugin.api.{
  Http,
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
  WikidataId
}
import upstreams.wikidata.{WikidataEntities, WikidataStatement}

import scala.language.experimental.captureChecking

final class Depictions(conf: WikidataSettings, commons: Commons) extends MediaCollection:
  def title: MediaCollection.Title = MediaCollection.Title("Commons depictions")
  override def description: MediaCollection.Description = MediaCollection.Description(
    "Pictures that depict events: Wikimedia Commons files whose structured data says P180 'depicts' the event's Wikidata item, and the images of the works its item lists as P1299 'depicted by'; licence read from Commons"
  )
  def role: MediaItem.Role = MediaItem.Role("depiction")
  override def matchRule: MediaMatchRule = MediaMatchRule.Own
  override def asks: Set[MediaTarget] = Set(MediaTarget.Events)
  override def requestIntervalMs: MediaCollection.RequestIntervalMs =
    MediaCollection.RequestIntervalMs.of(conf.interval.plain.toInt)
  def search(place: MediaPlace, http: Http^): Either[Plugin.Failure, Vector[Either[Plugin.Failure, MediaItem]]] =
    val _ = (place, http)
    Left(MediaRecord.refused("the depictions are about events"))

  override def searchTargets(places: Vector[MediaPlace], events: Vector[MediaEvent], http: Http^): MediaFound =
    val _ = places
    val targets = events.flatMap(e => e.wikidata.map(q => e -> q))
    val byItem: Vector[(Vector[WikidataId], Either[Plugin.Failure, Map[WikidataId, Vector[WikidataId]]])] =
      if !conf.depictedBy.plain then Vector.empty
      else
        targets.map(_._2).distinct.grouped(conf.batch.plain.toInt.max(1)).toVector.map { ids =>
          ids -> http
            .get(
              WikidataEntities
                .url(WikidataEntities.Api.of(conf.api.plain), ids, WikidataEntities.Maxlag.of(conf.maxlag.plain.toInt)),
              Vector.empty
            )
            .flatMap(a => WikidataEntities.claims(a.body, WikidataStatement.Property("P1299")))
        }
    val depicted = byItem.flatMap(_._2.toOption.toVector.flatMap(_.toVector)).toMap
    val works = depicted.values.toVector.flatten.distinct.grouped(conf.batch.plain.toInt.max(1)).toVector.map { ids =>
      MediaRecord
        .get(
          http,
          WikidataEntities
            .url(WikidataEntities.Api.of(conf.api.plain), ids, WikidataEntities.Maxlag.of(conf.maxlag.plain.toInt))
        )
        .flatMap(WikidataEntities.items(_, Set(WikidataStatement.Property("P18"))))
    }
    val images = works
      .flatMap(_.toOption.toVector.flatMap(_.toVector))
      .flatMap((q, item) =>
        WikidataStatement
          .best(item.statements, WikidataStatement.BestPer(1))
          .headOption
          .map(st => q -> Commons.title(st.file.plain))
      )
      .toMap
    val lag = if conf.commonsMaxlag.plain > 0 then s"&maxlag=${conf.commonsMaxlag.plain}" else ""
    val searches = targets.map { (event, qid) =>
      val url = Http.Url.of(
        s"${conf.commons.plain}?action=query&format=json&formatversion=2&list=search&srnamespace=6&srlimit=${conf.searchLimit.plain.max(1)}&srsearch=${Text.form(s"haswbstatement:P180=${qid.plain}")}$lag"
      )
      (
        event,
        qid,
        MediaRecord
          .get(http, url)
          .map(json =>
            MediaRecord(json)
              .at("query")
              .rows("search")
              .flatMap(_.text("title"))
              .filter(_.startsWith("File:"))
              .map(Commons.title)
          )
      )
    }
    val unanswered = byItem.collect { case (ids, Left(_)) => ids }.flatten.toSet
    val selected =
      searches.filter((_, qid, answer) => !unanswered(qid) && answer.isRight).flatMap { (event, qid, answer) =>
        val found =
          depicted
            .getOrElse(qid, Vector.empty)
            .flatMap(images.get)
            .map("P1299" -> _) ++ answer.toOption.toVector.flatten
            .map("P180" -> _)
        found.distinctBy(_._2).take(conf.perEvent.plain.toInt).zipWithIndex.map { case ((property, file), rank) =>
          (event, qid, property, file, rank)
        }
      }
    val (files, judged) = commons.items(selected.map(_._4).distinct, http)
    def target(event: MediaEvent): MediaTarget.Id =
      MediaTarget.Id(MediaTarget.Events, MediaTarget.Id.Value.of(event.id.plain))
    MediaFound(
      uses = selected.flatMap { (event, qid, property, file, rank) =>
        files
          .get(file)
          .map(item =>
            MediaUse(
              target(event),
              item,
              MediaUse.Rank.of(rank),
              Some(MediaUse.Statement.of(property)),
              Some(qid),
              note = Some(
                MediaUse.Note.of(s"$property ${if property == "P180" then "depicts" else "depicted by"} ${qid.plain}")
              )
            )
          )
      },
      asked = targets.map(t => target(t._1)),
      unanswered =
        searches.collect { case (event, qid, answer) if unanswered(qid) || answer.isLeft => target(event) }.toSet,
      read = MediaFound.Read.of(depicted.size + images.size),
      failed = byItem.collect { case (_, Left(p)) => MediaFound.Failed(MediaFound.Failed.About("Wikidata"), p) } ++
        works.collect { case Left(p) => MediaFound.Failed(MediaFound.Failed.About("Wikidata works"), p) } ++
        searches.collect { case (_, _, Left(p)) =>
          MediaFound.Failed(MediaFound.Failed.About("Commons search"), p)
        } ++ judged
    )

  override def completeAll(items: Vector[MediaItem], http: Http^): MediaCompleted = commons.thumbnails(items, http)
