package com.histmersion
package domain.media.imports
import com.histmersion.util.problem.Problem

import com.histmersion.pluginhost.{PluginMedia, Polite, SpiValues}

import com.histmersion.config.MediaCollectionConfig
import com.histmersion.domain.media.imports.{MediaMatch, MediaRecord}
import com.histmersion.plugin.*
import com.histmersion.domain.media.MediaRole
import com.histmersion.domain.catalogue.places.Wikidata
import com.histmersion.lint.{tolerated, LintRule}

final class PluginCollection(
    val provider: ImportService.Provider,
    col: MediaCollection,
    allowed: MediaCollectionConfig.Licences
) extends SearchedCollection:
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  val role: MediaRole.Wire = MediaRole.Wire(col.role.value)
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(LintRule.G47Fqn, "pending G47 (no FQN noise)")
  private val latest = col.latestYear.map(y => com.histmersion.Year(y.value))
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  val conf: MediaCollectionConfig =
    MediaCollectionConfig(
      enabled = MediaCollectionConfig.Enabled(true),
      apiUrl = MediaCollectionConfig.ApiUrl(""),
      imageUrl = MediaCollectionConfig.ImageUrl(""),
      candidates = MediaCollectionConfig.Candidates(0),
      perPlace = MediaCollectionConfig.PerPlace(col.perPlace.value),
      requestIntervalMs = MediaCollectionConfig.RequestIntervalMs(col.requestIntervalMs.value),
      displayPx = MediaCollectionConfig.DisplayPx(0),
      maxYear = MediaCollectionConfig.MaxYear(PluginCollection.maxYear(col.matchRule).value),
      licences = allowed
    )

  private val items = scala.collection.concurrent.TrieMap.empty[MediaItem.Key, MediaItem]

  def search(
      fetch: Polite,
      place: PlaceFacts
  ): Either[Problem, List[Either[Problem, MediaRecord]]] =
    PluginMedia
      .guardHttp(col.search(PluginCollection.place(place), PluginMedia.http(fetch)))
      .map(_.map(_.map { it =>
        items.update(it.key, it)
        PluginMedia.record(it)
      }))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(LintRule.G47Fqn, "pending G47 (no FQN noise)")
  override def matches(rec: MediaRecord, place: MediaMatch.PlaceInfo, resolve: MediaMatch.Resolve) =
    col.matchRule match
      case MediaMatchRule.Map(maxYear) => MediaMatch.map(rec, place, resolve, com.histmersion.Year(maxYear.value))
      case _                           => MediaMatch.museum(rec, place, resolve, latest)

  override def usesIds: Boolean = col.matchRule.isInstanceOf[MediaMatchRule.PlaceIds]

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  override def matchesWithIds(
      rec: MediaRecord,
      place: MediaMatch.PlaceInfo,
      resolve: MediaMatch.Resolve,
      resolveId: MediaMatch.ResolveId
  ) =
    col.matchRule match
      case MediaMatchRule.PlaceIds(deeper) =>
        MediaMatch.withIds(
          rec,
          place,
          resolveId,
          resolve,
          deeper.map(d => MediaRecord.Geography.Field(d.value)),
          latest
        )
      case _ => matches(rec, place, resolve)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  override def complete(fetch: Polite, rec: MediaRecord): Either[Problem, MediaRecord] =
    items.get(MediaItem.Key(rec.key.value)) match
      case None     => Right(rec)
      case Some(it) =>
        PluginMedia
          .guard(col.complete(it, PluginMedia.http(fetch)))
          .map(PluginMedia.record)

object PluginCollection:
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(LintRule.G47Fqn, "pending G47 (no FQN noise)")
  def maxYear(rule: MediaMatchRule): com.histmersion.Year = rule match
    case MediaMatchRule.Map(y) => com.histmersion.Year(y.value)
    case _                     => com.histmersion.Year(0)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def place(p: PlaceFacts): MediaPlace =
    MediaPlace(
      MediaPlace.Id(p.id.value),
      MediaPlace.Label(p.label.value),
      p.qid.flatMap(q => Wikidata.Id.option(q.value).flatMap(SpiValues.wikidata)),
      p.lat.flatMap(l => SpiValues.latitude(Latitude(l.value))),
      p.lon.flatMap(l => SpiValues.longitude(Longitude(l.value))),
      p.period.flatMap((a, b) => SpiValues.period(a, b))
    )
