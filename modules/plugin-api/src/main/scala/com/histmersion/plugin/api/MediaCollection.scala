package com.histmersion
package plugin.api

import scala.language.experimental.safe

trait MediaCollection:
  def title: MediaCollection.Title
  def description: MediaCollection.Description = MediaCollection.Description("")
  def role: MediaItem.Role
  def roles: Set[MediaItem.Role] = Set(role)
  def matchRule: MediaMatchRule = MediaMatchRule.Museum
  def perPlace: MediaCollection.PerPlace = MediaCollection.PerPlace(3)
  def requestIntervalMs: MediaCollection.RequestIntervalMs = MediaCollection.RequestIntervalMs(1000)
  def asks: Set[MediaTarget] = Set(MediaTarget.Places)
  def refusalBackoffMs: Vector[MediaCollection.RefusalBackoffMs] = Vector.empty
  def latestYear: Option[Year] = None
  def placesCarrying: Option[MediaCollection.PlacesCarrying] = None
  def check: Either[Plugin.Failure, Unit] = Right(())
  def search(place: MediaPlace, http: Http^): Either[Plugin.Failure, Vector[Either[Plugin.Failure, MediaItem]]]
  def searchEvent(event: MediaEvent, http: Http^): Either[Plugin.Failure, Vector[Either[Plugin.Failure, MediaItem]]] =
    val _ = (event, http)
    Right(Vector.empty)
  def complete(item: MediaItem, http: Http^): Either[Plugin.Failure, MediaItem] =
    val _ = http
    Right(item)

  def searchTargets(places: Vector[MediaPlace], events: Vector[MediaEvent], http: Http^): MediaFound =
    val asked = places.map(place =>
      MediaTarget.Id(MediaTarget.Places, MediaTarget.Id.Value.of(place.id.plain)) -> search(place, http)
    ) ++ events.map(event =>
      MediaTarget.Id(MediaTarget.Events, MediaTarget.Id.Value.of(event.id.plain)) -> searchEvent(event, http)
    )
    MediaFound(
      uses = asked.flatMap((target, answer) =>
        answer.toOption.toVector.flatten
          .collect { case Right(item) => item }
          .zipWithIndex
          .map((item, rank) => MediaUse(target, item, MediaUse.Rank.of(rank)))
      ),
      asked = asked.map(_._1),
      unanswered = asked.collect { case (target, Left(_)) => target }.toSet,
      read = MediaFound.Read.of(asked.map(_._2.fold(_ => 0, _.size)).sum),
      failed = asked.flatMap((target, answer) =>
        answer.fold(
          problem =>
            Vector(
              MediaFound.Failed(MediaFound.Failed.About.of(s"${title.plain} search for ${target.id.plain}"), problem)
            ),
          _.collect { case Left(problem) => MediaFound.Failed(MediaFound.Failed.About.of(target.id.plain), problem) }
        )
      )
    )

  def completeAll(items: Vector[MediaItem], http: Http^): MediaCompleted =
    val completed = items.map(item => item.key -> complete(item, http))
    MediaCompleted(
      completed.collect { case (key, Right(item)) => key -> item }.toMap,
      completed.collect { case (key, Left(problem)) =>
        MediaFound.Failed(MediaFound.Failed.About.of(key.plain), problem)
      }
    )

object MediaCollection:
  type Title = Title.T
  object Title extends Plugin.Value[String]
  type Description = Description.T
  object Description extends Plugin.Value[String]
  type PerPlace = PerPlace.T
  object PerPlace extends Plugin.Value[Int]
  type RequestIntervalMs = RequestIntervalMs.T
  object RequestIntervalMs extends Plugin.Value[Int]
  type RefusalBackoffMs = RefusalBackoffMs.T
  object RefusalBackoffMs extends Plugin.Value[Long]
  type PlacesCarrying = PlacesCarrying.T
  object PlacesCarrying extends Plugin.Value[String]
