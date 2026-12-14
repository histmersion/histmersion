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
  WikidataId
}
import upstreams.wikidata.{WikidataEntities, WikidataItem, WikidataStatement}

import io.scalaland.chimney.dsl.*

import scala.language.experimental.captureChecking

final class WikidataPictures(conf: WikidataSettings, commons: Commons) extends MediaCollection:
  def title: MediaCollection.Title = MediaCollection.Title("Wikidata pictures")
  override def description: MediaCollection.Description = MediaCollection.Description(
    "Pictures of places and events from their Wikidata items (image, locator map, plan, aerial view, route map), licensed on Wikimedia Commons; a job asks about every place on the map not asked yet (one per Wikidata item, most-cited sites first), batch by batch, and resumes where it stopped"
  )
  def role: MediaItem.Role = MediaItem.Role("image")
  override def roles: Set[MediaItem.Role] = (conf.placeRoles ++ conf.eventRoles).map(_._2).toSet + role
  override def matchRule: MediaMatchRule = MediaMatchRule.Own
  override def asks: Set[MediaTarget] = Set(MediaTarget.Places, MediaTarget.Events)
  override def requestIntervalMs: MediaCollection.RequestIntervalMs =
    MediaCollection.RequestIntervalMs.of(conf.interval.plain.toInt)
  def search(place: MediaPlace, http: Http^): Either[Plugin.Failure, Vector[Either[Plugin.Failure, MediaItem]]] =
    val _ = (place, http)
    Left(MediaRecord.refused("the Wikidata pictures are found for a batch of targets at once"))

  override def searchTargets(places: Vector[MediaPlace], events: Vector[MediaEvent], http: Http^): MediaFound =
    val targets = events.flatMap(e =>
      e.wikidata.map(q => (MediaTarget.Id(MediaTarget.Events, MediaTarget.Id.Value.of(e.id.plain)), q, conf.eventRoles))
    ) ++
      places.flatMap(p =>
        p.wikidata.map(q =>
          (MediaTarget.Id(MediaTarget.Places, MediaTarget.Id.Value.of(p.id.plain)), q, conf.placeRoles)
        )
      )
    val properties = (conf.placeRoles ++ conf.eventRoles).map(_._1).toSet
    val answers: Vector[(Vector[WikidataId], Either[Plugin.Failure, Map[WikidataId, WikidataItem]])] =
      targets.map(_._2).distinct.grouped(conf.batch.plain.toInt.max(1)).toVector.map { ids =>
        ids -> MediaRecord
          .get(
            http,
            WikidataEntities
              .url(WikidataEntities.Api.of(conf.api.plain), ids, WikidataEntities.Maxlag.of(conf.maxlag.plain.toInt))
          )
          .flatMap(WikidataEntities.items(_, properties))
      }
    val entities = answers.flatMap(_._2.toOption.toVector.flatMap(_.toVector)).toMap
    val missing = answers.collect { case (ids, Left(_)) => ids }.flatten.toSet
    val selected = targets
      .flatMap { (target, qid, roles) =>
        entities
          .get(qid)
          .toVector
          .flatMap(entity =>
            roles.flatMap { (property, role) =>
              WikidataStatement
                .best(
                  entity.statements.filter(_.property == property),
                  WikidataStatement.BestPer.of(conf.perProperty.plain.toInt)
                )
                .zipWithIndex
                .map((statement, rank) => (target, qid, property, role, Commons.title(statement.file.plain), rank))
            }
          )
      }
      .filter(_._5.plain.nonEmpty)
    val (files, judged) = commons.items(selected.map(_._5).distinct, http)
    MediaFound(
      uses = selected.flatMap { (target, qid, property, role, file, rank) =>
        files
          .get(file)
          .map(item =>
            MediaUse(
              target,
              item.into[MediaItem].withFieldConst(_.role, Some(role)).transform,
              MediaUse.Rank.of(rank),
              Some(MediaUse.Statement.of(property.plain)),
              Some(qid)
            )
          )
      },
      asked = targets.map(_._1),
      unanswered = targets.filter(t => missing(t._2)).map(_._1).toSet,
      read = MediaFound.Read.of(entities.size),
      failed = answers.collect { case (_, Left(problem)) =>
        MediaFound.Failed(MediaFound.Failed.About("Wikidata"), problem)
      } ++ judged,
      categories = targets.filter(_._1.kind == MediaTarget.Places).flatMap { (target, qid, _) =>
        entities
          .get(qid)
          .flatMap(_.commonsCategory)
          .map(c => MediaFound.Category.Target.of(target.id.plain) -> MediaFound.Category.Name.of(c.plain))
      }
    )

  override def completeAll(items: Vector[MediaItem], http: Http^): MediaCompleted = commons.thumbnails(items, http)
