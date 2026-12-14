package com.histmersion
package fixtures.testkitprobe

import plugin.api.{
  Credential,
  Http,
  Licence,
  LicenceReader,
  MediaCollection,
  MediaItem,
  MediaMatchRule,
  MediaPlace,
  MediaRights,
  Plugin
}

import scala.language.experimental.captureChecking

final class MediaProbe(entry: Http.Url, credential: Option[Credential], own: Boolean, licences: LicenceReader)
    extends MediaCollection:
  def title: MediaCollection.Title = MediaCollection.Title("Crafted media")
  def role: MediaItem.Role = MediaItem.Role("image")
  override def matchRule: MediaMatchRule = if own then MediaMatchRule.Own else MediaMatchRule.Museum
  override def requestIntervalMs: MediaCollection.RequestIntervalMs = MediaCollection.RequestIntervalMs(0)
  def search(place: MediaPlace, http: Http^): Either[Plugin.Failure, Vector[Either[Plugin.Failure, MediaItem]]] =
    http
      .get(
        entry,
        credential.toVector.map(key => Http.Header(Http.Header.Name("X-Api-Key"), Http.Header.Value.Hidden(key)))
      )
      .map(_ =>
        Vector(
          Right(
            MediaItem(
              MediaItem.Key.of(place.id.plain),
              MediaItem.Title.of(place.label.plain),
              MediaItem.PageUrl("https://zq.example/record"),
              Some(MediaItem.ImageUrl("https://zq.example/image.png")),
              licences
                .readName(Licence("CC0"))
                .id
                .toRight(Plugin.Failure.NotFound)
                .map(licence => MediaRights(licence, None, None, MediaRights.Credit("Crafted fixture")))
            )
          ),
          Left(Plugin.Failure.Broken(Plugin.Failure.Breakage.Garbled))
        )
      )
