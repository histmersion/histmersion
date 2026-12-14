package com.histmersion
package util.plugins.guard.probe

import plugin.api.{
  Http,
  Licence,
  MediaCollection,
  MediaItem,
  MediaMatchRule,
  MediaPlace,
  MediaRights,
  Plugin,
  Registry,
  Settings
}

import java.util.concurrent.CountDownLatch

final class MediaProbe(id: Plugin.Info.Id, name: Registry.Id, mode: MediaProbe.Mode, label: String = "fixture")
    extends Plugin:
  def info: Plugin.Info = Plugin.Info(id, Plugin.Info.Version("1"), Plugin.Spi.current)
  def register(settings: Settings, context: Plugin.Context^): Either[Plugin.Failure, Unit] =
    for
      _ <- settings.credential(Settings.Key("api-key"))
      _ <- context.mediaCollections.add(name, MediaProbe.Collection(mode, label, context.http))
      _ <-
        if mode == MediaProbe.Mode.Duplicate then
          context.mediaCollections.add(name, MediaProbe.Collection(mode, label, context.http))
        else Right(())
      _ <- if mode == MediaProbe.Mode.Fail then Left(Plugin.Failure.NotFound) else Right(())
    yield ()

object MediaProbe:
  enum Mode derives CanEqual:
    case Register, Fail, Throw, Block, Duplicate, RefuseCheck

  final class Collection(mode: Mode, label: String, retained: Http^) extends MediaCollection:
    def title: MediaCollection.Title =
      if mode == Mode.Throw then throw IllegalStateException("media metadata failed")
      MediaCollection.Title.of(label)
    def role: MediaItem.Role = MediaItem.Role("image")
    override def matchRule: MediaMatchRule = MediaMatchRule.Own
    override def check: Either[Plugin.Failure, Unit] =
      if mode == Mode.RefuseCheck then Left(Plugin.Failure.Refused(Plugin.Failure.Reason("fixture needs a key")))
      else Right(())
    override def requestIntervalMs: MediaCollection.RequestIntervalMs = MediaCollection.RequestIntervalMs(0)
    def search(place: MediaPlace, http: Http^): Either[Plugin.Failure, Vector[Either[Plugin.Failure, MediaItem]]] =
      val _ = http
      if mode == Mode.Block then CountDownLatch(1).await()
      retained
        .get(Http.Url("https://api.zq.example/media"), Vector.empty)
        .map(_ =>
          Vector(
            Right(
              MediaItem(
                MediaItem.Key.of(place.id.plain),
                MediaItem.Title.of(label),
                MediaItem.PageUrl("https://api.zq.example/record"),
                None,
                Right(MediaRights(Licence("CC0-1.0"), None, None, MediaRights.Credit("Crafted")))
              )
            ),
            Left(Plugin.Failure.NotFound)
          )
        )
