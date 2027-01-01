package com.histmersion
package api.settings.instance

import api.kernel.BuildId
import api.kernel.time.Year
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

final case class UiConfig(
    tiles: UiConfig.Tiles,
    tilesMaxZoom: UiConfig.Zoom,
    markerRadius: UiConfig.Pixels,
    viewportDebounceMs: UiConfig.Millis,
    pageSize: UiConfig.Rows,
    facetSuggestions: UiConfig.Rows,
    placeSearchLetters: UiConfig.Letters,
    treeDepth: UiConfig.Depth,
    treeSamples: UiConfig.Rows,
    maxBuckets: UiConfig.Limit,
    debounce: UiConfig.Debounce,
    time: UiConfig.Time,
    published: UiConfig.Published,
    narrowMaxWidthPx: UiConfig.Pixels,
    narrowMaxHeightPx: UiConfig.Pixels,
    tabletMaxWidthPx: UiConfig.Pixels,
    events: UiConfig.Events,
    mapTiles: UiConfig.MapTiles,
    countersPollSeconds: UiConfig.Seconds,
    jobPollMs: UiConfig.Millis,
    keyRequired: UiConfig.KeyRequired,
    tilesTone: UiConfig.Tone,
    tilesMuted: UiConfig.Tiles,
    docsUrl: UiConfig.Docs,
    doiResolver: UiConfig.DoiResolver,
    mapStart: UiConfig.MapStart,
    setupDue: UiConfig.SetupDue,
    buildId: BuildId,
    baseMapSource: UiConfig.BaseMapSource,
    mapLanguage: UiConfig.MapLanguage,
    agentsEnabled: UiConfig.AgentsEnabled
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object UiConfig:
  type BaseMapSource = BaseMapSource.T
  object BaseMapSource extends Newtype[String, Pure]

  type MapLanguage = MapLanguage.T
  object MapLanguage extends Newtype[String, Pure]

  type AgentsEnabled = AgentsEnabled.T
  object AgentsEnabled extends Newtype[Boolean, Pure]

  type DoiResolver = DoiResolver.T
  object DoiResolver extends Newtype[String, Pure]

  type Letters = Letters.T
  object Letters extends Newtype[Int, Pure]

  final case class Debounce(suggestMs: Millis, searchMs: Millis, reloadMs: Millis, previewMs: Millis)
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Time(min: Year, max: Year, defaultFrom: Year, defaultTo: Year)
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Published(min: Year, max: Year) derives KindlingsJsonValueCodec, KindlingsSchema

  final case class Events(
      localFadeSeconds: Interval,
      regionalFadeSeconds: Interval,
      mapLimit: Limit,
      outlineToleranceDeg: Degrees
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class MapTiles(maxZoom: Zoom, playbackBucketSeconds: Interval)
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class MapStart(
      mode: MapStart.Mode,
      lat: Degrees,
      lon: Degrees,
      zoom: MapStart.Level,
      label: MapStart.Label
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  object MapStart:
    type Mode = Mode.T
    object Mode extends Newtype[String, Pure]

    type Level = Level.T
    object Level extends Newtype[Double, Pure]

    type Label = Label.T
    object Label extends Newtype[String, Pure]

  type Tiles = Tiles.T
  object Tiles extends Newtype[String, Pure]

  type Zoom = Zoom.T
  object Zoom extends Newtype[Int, Pure]

  type Pixels = Pixels.T
  object Pixels extends Newtype[Int, Pure]

  type Millis = Millis.T
  object Millis extends Newtype[Int, Pure]

  type Seconds = Seconds.T
  object Seconds extends Newtype[Int, Pure]

  type Rows = Rows.T
  object Rows extends Newtype[Int, Pure]

  type Limit = Limit.T
  object Limit extends Newtype[Int, Pure]

  type Depth = Depth.T
  object Depth extends Newtype[Int, Pure]

  type Interval = Interval.T
  object Interval extends Newtype[Double, Pure]

  type Degrees = Degrees.T
  object Degrees extends Newtype[Double, Pure]

  type KeyRequired = KeyRequired.T
  object KeyRequired extends Newtype[Boolean, Pure]

  type Tone = Tone.T
  object Tone extends Newtype[String, Pure]

  type Docs = Docs.T
  object Docs extends Newtype[String, Pure]

  type SetupDue = SetupDue.T
  object SetupDue extends Newtype[Boolean, Pure]
