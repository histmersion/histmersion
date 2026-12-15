package com.histmersion
package fixtures.mediatrace

import plugin.api.{
  Http,
  Licence,
  MediaCollection,
  MediaEvent,
  MediaFound,
  MediaItem,
  MediaMatchRule,
  MediaPlace,
  MediaRights,
  MediaTarget,
  MediaUse,
  Period,
  Plugin,
  Registry,
  Settings,
  Year
}

import scala.language.experimental.captureChecking

final class MediaTrace extends Plugin:
  def info: Plugin.Info =
    Plugin.Info(Plugin.Info.Id("zq-own"), Plugin.Info.Version("0.1.0"), Plugin.Spi.current)

  def register(settings: Settings, context: Plugin.Context^): Either[Plugin.Failure, Unit] =
    for
      own <- MediaTrace.url(settings, Settings.Key("own-url"))
      searched <- MediaTrace.url(settings, Settings.Key("search-url"))
      _ <- context.mediaCollections.add(Registry.Id("zq-own"), MediaTrace.Own(own))
      _ <- context.mediaCollections.add(Registry.Id("zq-search"), MediaTrace.Searched(searched))
    yield ()

object MediaTrace:
  private def url(settings: Settings, key: Settings.Key): Either[Plugin.Failure, Http.Url] =
    settings
      .text(key)
      .flatMap(_.toRight(Plugin.Failure.Invalid(Plugin.Failure.Field.of(key.plain))))
      .map(value => Http.Url.of(value.plain))

  final class Own(base: Http.Url) extends MediaCollection:
    def title: MediaCollection.Title = MediaCollection.Title("Zq own pictures")
    def role: MediaItem.Role = MediaItem.Role("image")
    override def matchRule: MediaMatchRule = MediaMatchRule.Own
    override def asks: Set[MediaTarget] = Set(MediaTarget.Places, MediaTarget.Events)
    override def requestIntervalMs: MediaCollection.RequestIntervalMs = MediaCollection.RequestIntervalMs(0)
    def search(place: MediaPlace, http: Http^): Either[Plugin.Failure, Vector[Either[Plugin.Failure, MediaItem]]] =
      val _ = (place, http)
      Right(Vector.empty)

    override def searchTargets(places: Vector[MediaPlace], events: Vector[MediaEvent], http: Http^): MediaFound =
      val _ = http.get(Http.Url.of(s"${base.plain}/batch"), Vector.empty)
      val uses = places.flatMap { place =>
        val target = MediaTarget.Id(MediaTarget.Places, MediaTarget.Id.Value.of(place.id.plain))
        Vector(
          MediaUse(
            target,
            item(place.id.plain + "-by", "CC BY 4.0", Some(MediaRights.Author("Zq")), None),
            MediaUse.Rank(0),
            Some(MediaUse.Statement("P18")),
            note = Some(MediaUse.Note("its own picture"))
          ),
          MediaUse(
            target,
            item(
              place.id.plain + "-nc",
              licence = "CC BY-NC 4.0",
              Some(MediaRights.Author("Zq")),
              Some(MediaItem.Role("plan"))
            ),
            MediaUse.Rank(1)
          ),
          MediaUse(
            target,
            item(place.id.plain + "-anon", licence = "cc-by-sa-4.0", None, Some(MediaItem.Role("locator-map"))),
            MediaUse.Rank(2)
          )
        )
      } ++ events.map { event =>
        MediaUse(
          MediaTarget.Id(MediaTarget.Events, MediaTarget.Id.Value.of(event.id.plain)),
          item(event.id.plain + "-pd", "https://creativecommons.org/publicdomain/mark/1.0/", None, None),
          MediaUse.Rank(0),
          basis = Some(MediaUse.Basis("the event's own item"))
        )
      }
      MediaFound(
        uses,
        places.map(place => MediaTarget.Id(MediaTarget.Places, MediaTarget.Id.Value.of(place.id.plain))) ++
          events.map(event => MediaTarget.Id(MediaTarget.Events, MediaTarget.Id.Value.of(event.id.plain))),
        read = MediaFound.Read.of(uses.size),
        notTaken = Vector(MediaFound.NotTaken("a statement the plugin did not take"))
      )

    private def item(
        key: String,
        licence: String,
        author: Option[MediaRights.Author],
        role: Option[MediaItem.Role]
    ): MediaItem =
      MediaItem(
        MediaItem.Key.of(key),
        MediaItem.Title.of(s"Zq picture $key"),
        MediaItem.PageUrl.of(s"${base.plain}/page/$key"),
        Some(MediaItem.ImageUrl.of(s"${base.plain}/img/$key.jpg")),
        Right(MediaRights(Licence.of(licence), None, author, MediaRights.Credit.of(s"Zq picture $key, $licence"))),
        role = role
      )

  final class Searched(base: Http.Url) extends MediaCollection:
    def title: MediaCollection.Title = MediaCollection.Title("Zq searched objects")
    def role: MediaItem.Role = MediaItem.Role("object")
    override def requestIntervalMs: MediaCollection.RequestIntervalMs = MediaCollection.RequestIntervalMs(0)
    def search(place: MediaPlace, http: Http^): Either[Plugin.Failure, Vector[Either[Plugin.Failure, MediaItem]]] =
      http.get(Http.Url.of(s"${base.plain}/q?label=${place.label.plain}"), Vector.empty).map { _ =>
        Vector(
          Right(item(key = "s1", licence = "CC0-1.0", geography = place.label.plain)),
          Right(item(key = "s2", licence = "All rights reserved", geography = place.label.plain)),
          Right(item(key = "s3", licence = "CC BY 4.0", geography = "Nowhere at all")),
          Left(Plugin.Failure.Unreadable(Plugin.Failure.Reason("an unreadable record")))
        )
      }

    private def item(key: String, licence: String, geography: String): MediaItem =
      MediaItem(
        MediaItem.Key.of(key),
        MediaItem.Title.of(s"Zq object $key"),
        MediaItem.PageUrl.of(s"${base.plain}/objects/$key"),
        Some(MediaItem.ImageUrl.of(s"${base.plain}/img/$key.jpg")),
        Right(
          MediaRights(
            Licence.of(licence),
            None,
            Some(MediaRights.Author("Zq Museum")),
            MediaRights.Credit.of(s"Zq object $key")
          )
        ),
        geography = Vector(MediaItem.Geography.Field("find_spot") -> MediaItem.Geography.Value.of(geography)),
        period = Period.from(Year(-1500), Year(-1300)).toOption
      )
