package com.histmersion
package util.plugins.guard

import domain.kernel.problem.Problems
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
  Plugin,
  Year
}
import util.plugins.{ProviderCalled, Staged}
import util.plugins.PluginGeneration.*
import util.runtime.RateGate

import io.scalaland.chimney.dsl.*

import java.time.{Clock, Duration}

final class MediaCall private[guard] (collection: Staged.Contribution[MediaCollection], call: PluginCall):
  def describe: Either[Problems, MediaCall.Description] =
    collection
      .lend([C^] =>
        (value: MediaCollection^{C}) =>
          call.guarded(ProviderCalled.Operation.media(ProviderCalled.Media.Describe)) {
            val fields = (
              value.title,
              value.description,
              value.role,
              value.roles,
              value.matchRule,
              value.perPlace,
              value.requestIntervalMs,
              value.asks,
              value.refusalBackoffMs,
              value.latestYear,
              value.placesCarrying
            )
            Either.cond(
              fields._6.plain > 0 && fields._7.plain >= 0 && fields._9.forall(_.plain >= 0) &&
                fields._4.contains(fields._3) && fields._8.nonEmpty,
              fields,
              Plugin.Failure.Invalid(Plugin.Failure.Field("media metadata"))
            )
          }
      )
      .map(_.transformInto[MediaCall.Description])

  def check: Either[Problems, Unit] =
    collection.lend([C^] =>
      (value: MediaCollection^{C}) =>
        call.guarded(ProviderCalled.Operation.media(ProviderCalled.Media.Check))(value.check)
    )

  def search(place: MediaPlace, http: Http^): Either[Problems, Vector[Either[Plugin.Failure, MediaItem]]] =
    collection.lend([C^] =>
      (value: MediaCollection^{C}) =>
        call.guarded(ProviderCalled.Operation.media(ProviderCalled.Media.Search))(value.search(place, http))
    )

  def searchEvent(event: MediaEvent, http: Http^): Either[Problems, Vector[Either[Plugin.Failure, MediaItem]]] =
    collection.lend([C^] =>
      (value: MediaCollection^{C}) =>
        call.guarded(ProviderCalled.Operation.media(ProviderCalled.Media.SearchEvent))(value.searchEvent(event, http))
    )

  def complete(item: MediaItem, http: Http^): Either[Problems, MediaItem] =
    collection.lend([C^] =>
      (value: MediaCollection^{C}) =>
        call.guarded(ProviderCalled.Operation.media(ProviderCalled.Media.Complete))(
          value
            .complete(item, http)
            .flatMap(completed =>
              Either.cond(completed.key == item.key, completed, Plugin.Failure.Invalid(Plugin.Failure.Field("key")))
            )
        )
    )

  def searchTargets(places: Vector[MediaPlace], events: Vector[MediaEvent], http: Http^): Either[Problems, MediaFound] =
    collection.lend([C^] =>
      (value: MediaCollection^{C}) =>
        call.guarded(ProviderCalled.Operation.media(ProviderCalled.Media.SearchTargets)) {
          val targets =
            places.map(place => MediaTarget.Id(MediaTarget.Places, MediaTarget.Id.Value.of(place.id.plain))) ++
              events.map(event => MediaTarget.Id(MediaTarget.Events, MediaTarget.Id.Value.of(event.id.plain)))
          if targets.distinct.size != targets.size then Left(Plugin.Failure.Invalid(Plugin.Failure.Field("targets")))
          else
            val found = value.searchTargets(places, events, http)
            val asked = found.asked.toSet
            Either.cond(
              found.asked.distinct.size == found.asked.size &&
                asked.subsetOf(targets.toSet) && found.unanswered.subsetOf(asked) && found.read.plain >= 0 &&
                found.uses.forall(use => asked(use.target) && !found.unanswered(use.target) && use.rank.plain >= 0) &&
                found.categories.forall((target, _) => places.exists(_.id.plain == target.plain)),
              found,
              Plugin.Failure.Invalid(Plugin.Failure.Field("targets"))
            )
        }
    )

  def completeAll(items: Vector[MediaItem], http: Http^): Either[Problems, MediaCompleted] =
    collection.lend([C^] =>
      (value: MediaCollection^{C}) =>
        call.guarded(ProviderCalled.Operation.media(ProviderCalled.Media.CompleteAll)) {
          val completed = value.completeAll(items, http)
          val asked = items.map(_.key).toSet
          Either.cond(
            completed.items.forall((key, item) => asked(key) && item.key == key),
            completed,
            Plugin.Failure.Invalid(Plugin.Failure.Field("keys"))
          )
        }
    )

  def paced[A](http: Http^, clock: Clock)(use: Http^ => Either[Problems, A]): Either[Problems, A] =
    describe.flatMap(description =>
      use(new PacedHttp(http, RateGate(clock, Duration.ofMillis(description.requestIntervalMs.plain.toLong))))
    )

  def download(url: Http.Url, http: Http^): Either[Problems, Http.Answer] =
    call.guarded(ProviderCalled.Operation.media(ProviderCalled.Media.Download))(http.get(url, Vector.empty))

object MediaCall:
  final case class Description(
      title: MediaCollection.Title,
      description: MediaCollection.Description,
      role: MediaItem.Role,
      roles: Set[MediaItem.Role],
      matchRule: MediaMatchRule,
      perPlace: MediaCollection.PerPlace,
      requestIntervalMs: MediaCollection.RequestIntervalMs,
      asks: Set[MediaTarget],
      refusalBackoffMs: Vector[MediaCollection.RefusalBackoffMs],
      latestYear: Option[Year],
      placesCarrying: Option[MediaCollection.PlacesCarrying]
  ) derives CanEqual
