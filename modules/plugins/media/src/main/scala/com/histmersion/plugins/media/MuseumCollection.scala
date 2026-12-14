package com.histmersion
package plugins.media

import plugin.api.{Http, MediaCollection, MediaItem, Plugin, Uri, Year}

abstract class MuseumCollection(conf: MediaSettings) extends MediaCollection:
  def role: MediaItem.Role = MediaItem.Role("object")
  override def perPlace: MediaCollection.PerPlace = MediaCollection.PerPlace.of(conf.perPlace.plain.toInt)
  override def requestIntervalMs: MediaCollection.RequestIntervalMs =
    MediaCollection.RequestIntervalMs.of(conf.interval.plain.toInt)
  override def refusalBackoffMs: Vector[MediaCollection.RefusalBackoffMs] =
    conf.backoff.map(n => MediaCollection.RefusalBackoffMs.of(n.plain))
  override def latestYear: Option[Year] = Option.when(conf.maxYear.plain != 0)(Year.of(conf.maxYear.plain.toInt))
  override def check: Either[Plugin.Failure, Unit] =
    Either.cond(conf.enabled.plain, (), MediaRecord.refused("collection disabled"))
  protected def headers: Either[Plugin.Failure, Vector[Http.Header]] =
    check
      .flatMap(_ =>
        Either.cond(
          conf.keyHost.exists(host => Uri.parse(conf.api.plain).flatMap(_.host).contains(host.plain)),
          (),
          Plugin.Failure.Broken(Plugin.Failure.Breakage.Ungranted)
        )
      )
      .flatMap(_ => conf.key.toRight(MediaRecord.refused("a free API key is required; set api-key")))
      .map(key => Vector(Http.Header(Http.Header.Name("X-Api-Key"), Http.Header.Value.Hidden(key))))
