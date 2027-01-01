package com.histmersion
package config.settings

import kernel.Newtype
import kernel.boundary.config.NewtypeConfig.given
import util.settings.Setting

import hearth.kindlings.sconfigderivation.ConfigReader
import io.github.iltotore.iron.constraint.any.Pure
import org.ekrich.config.Config

final case class Ui(
    tiles: Ui.Tiles,
    tilesMaxZoom: Ui.Zoom,
    markerRadius: Ui.Pixels,
    viewportDebounceMs: Ui.Millis,
    pageSize: Ui.Rows,
    facetSuggestions: Ui.Rows,
    placeSearchLetters: Ui.Letters,
    treeDepth: Ui.Depth,
    treeSamples: Ui.Rows,
    maxBuckets: Ui.Limit,
    debounce: Ui.Debounce,
    time: Ui.Time,
    published: Ui.Published,
    narrowMaxWidthPx: Ui.Pixels,
    narrowMaxHeightPx: Ui.Pixels,
    tabletMaxWidthPx: Ui.Pixels,
    events: Ui.Events,
    mapTiles: Ui.MapTiles,
    countersPollSeconds: Ui.Seconds,
    jobPollMs: Ui.Millis,
    tilesTone: Ui.Tone,
    tilesMuted: Ui.Tiles,
    docsUrl: Ui.Docs,
    doiResolver: Ui.DoiResolver,
    mapStart: Ui.MapStart,
    baseMapSource: Ui.BaseMapSource,
    theme: Ui.Theme
) derives ConfigReader

object Ui:
  type BaseMapSource = BaseMapSource.T
  object BaseMapSource extends Newtype[String, Pure]

  type Theme = Theme.T
  object Theme extends Newtype[String, Pure]

  type DoiResolver = DoiResolver.T
  object DoiResolver extends Newtype[String, Pure]

  type Letters = Letters.T
  object Letters extends Newtype[Int, Pure]

  final case class Debounce(suggestMs: Millis, searchMs: Millis, reloadMs: Millis, previewMs: Millis)
      derives ConfigReader

  final case class Time(min: Year, max: Year, defaultFrom: Year, defaultTo: Year) derives ConfigReader

  final case class Published(min: Year, max: Year) derives ConfigReader

  final case class Events(
      localFadeSeconds: Interval,
      regionalFadeSeconds: Interval,
      mapLimit: Limit,
      outlineToleranceDeg: Degrees
  ) derives ConfigReader

  final case class MapTiles(maxZoom: Zoom, playbackBucketSeconds: Interval) derives ConfigReader

  final case class MapStart(
      mode: MapStart.Mode,
      lat: Degrees,
      lon: Degrees,
      zoom: MapStart.Level,
      label: MapStart.Label
  ) derives ConfigReader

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

  type Year = Year.T
  object Year extends Newtype[Long, Pure]

  type Interval = Interval.T
  object Interval extends Newtype[Double, Pure]

  type Degrees = Degrees.T
  object Degrees extends Newtype[Double, Pure]

  type Tone = Tone.T
  object Tone extends Newtype[String, Pure]

  type Docs = Docs.T
  object Docs extends Newtype[String, Pure]

  final case class Block(ui: Ui) derives ConfigReader

  final case class Root(histmersion: Block) derives ConfigReader

  def of(root: Config): Either[Setting.Problem, Ui] =
    ConfigReader[Root]
      .from(root.root)
      .left
      .map(_ => Setting.Problem.Malformed(Setting.Key("histmersion.ui")))
      .map(_.histmersion.ui)
