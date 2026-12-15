package com.histmersion
package plugins.media

import plugin.api.{MediaItem, Plugin, Settings}
import upstreams.wikidata.WikidataStatement

final case class WikidataSettings(
    api: Settings.Text,
    commons: Settings.Text,
    batch: Settings.Number,
    commonsBatch: Settings.Number,
    maxlag: Settings.Number,
    commonsMaxlag: Settings.Number,
    display: Settings.Number,
    thumb: Settings.Number,
    perProperty: Settings.Number,
    interval: Settings.Number,
    placeRoles: Vector[(WikidataStatement.Property, MediaItem.Role)],
    eventRoles: Vector[(WikidataStatement.Property, MediaItem.Role)],
    perEvent: Settings.Number,
    searchLimit: Settings.Number,
    depictedBy: Settings.Flag
)

object WikidataSettings:
  def read(settings: Settings): Either[Plugin.Failure, WikidataSettings] =
    def text(key: String): Either[Plugin.Failure, Settings.Text] =
      settings.text(Settings.Key.of("media." + key)).flatMap(_.toRight(MediaRecord.missing(key)))
    def number(key: String): Either[Plugin.Failure, Settings.Number] = settings
      .number(Settings.Key.of("media." + key))
      .flatMap(_.filter(n => n.plain >= 0 && n.plain.isValidInt).toRight(MediaRecord.missing(key)))
    def roles(value: Settings.Text): Either[Plugin.Failure, Vector[(WikidataStatement.Property, MediaItem.Role)]] =
      val entries = value.plain.split(",").toVector.map(_.trim).filter(_.nonEmpty)
      val parsed = entries.flatMap(_.split(":", 2).toVector match
        case Vector(property, role) if property.matches("P[1-9][0-9]*") && role.nonEmpty =>
          Some(WikidataStatement.Property.of(property) -> MediaItem.Role.of(role))
        case _ => None)
      Either.cond(entries.size == parsed.size, parsed, MediaRecord.missing("properties"))
    for
      api <- text("wikidata.api-url")
      commons <- text("commons.api-url")
      batch <- number("wikidata.batch")
      commonsBatch <- number("commons.batch")
      maxlag <- number("wikidata.maxlag")
      commonsMaxlag <- number("commons.maxlag")
      display <- number("display-px")
      thumb <- number("thumb-px")
      per <- number("per-property")
      interval <- number("request-interval-ms")
      places <- text("wikidata.place-properties").flatMap(roles)
      events <- text("wikidata.event-properties").flatMap(roles)
      perEvent <- number("depicts.per-event")
      searchLimit <- number("depicts.search-limit")
      depictedBy <- settings.flag(Settings.Key("media.depicts.depicted-by"))
    yield WikidataSettings(
      api = api,
      commons = commons,
      batch = batch,
      commonsBatch = commonsBatch,
      maxlag = maxlag,
      commonsMaxlag = commonsMaxlag,
      display = display,
      thumb = thumb,
      perProperty = per,
      interval = interval,
      placeRoles = places,
      eventRoles = events,
      perEvent = perEvent,
      searchLimit = searchLimit,
      depictedBy.getOrElse(Settings.Flag(literal = true))
    )
