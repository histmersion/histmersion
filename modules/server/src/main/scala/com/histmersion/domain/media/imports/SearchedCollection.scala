package com.histmersion
package domain.media.imports
import com.histmersion.util.problem.Problem

import com.histmersion.plugin.Plugin
import com.histmersion.pluginhost.{PluginMedia, Polite}

import com.histmersion.config.{MediaCollectionConfig, MediaConfig}
import com.histmersion.domain.catalogue.places.ExternalIds
import com.histmersion.domain.DeepTime
import com.histmersion.domain.media.MediaRole
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

trait SearchedCollection:
  def provider: ImportService.Provider

  def role: MediaRole.Wire
  def conf: MediaCollectionConfig

  def search(
      fetch: Polite,
      place: PlaceFacts
  ): Either[Problem, List[Either[Problem, MediaRecord]]]

  def matches(
      rec: MediaRecord,
      place: MediaMatch.PlaceInfo,
      resolve: MediaMatch.Resolve
  ): Either[MediaMatch.Unmatched, MediaMatch.Basis] =
    MediaMatch.museum(rec, place, resolve)

  def usesIds: Boolean = false

  def matchesWithIds(
      rec: MediaRecord,
      place: MediaMatch.PlaceInfo,
      resolve: MediaMatch.Resolve,
      resolveId: MediaMatch.ResolveId
  ): Either[MediaMatch.Unmatched, MediaMatch.Basis] = matches(rec, place, resolve)

  def complete(fetch: Polite, rec: MediaRecord): Either[Problem, MediaRecord] = Right(rec)

object SearchedCollection:
  type DistanceKm = DistanceKm.T
  object DistanceKm extends Newtype[Double, Pure]
  type LicenceKey = LicenceKey.T
  object LicenceKey extends Newtype[String, Pure]

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def infoId(p: PlaceFacts): MediaMatch.PlaceInfo.Id = MediaMatch.PlaceInfo.Id(p.id.value)

  def resolveFor(
      target: PlaceFacts,
      named: Map[MediaMatch.PlaceInfo.Keys, List[PlaceFacts]],
      sameSiteKm: MediaConfig.SameSiteKm
  ): MediaMatch.Resolve =
    key =>
      named.getOrElse(key, Nil).map(p => if equivalent(target, p, sameSiteKm) then infoId(target) else infoId(p)).toSet

  def resolveIdFor(
      target: PlaceFacts,
      own: Set[(ExternalIds.Scheme, ExternalIds.ExternalId)],
      byId: Map[(ExternalIds.Scheme, ExternalIds.ExternalId), List[PlaceFacts]],
      sameSiteKm: MediaConfig.SameSiteKm
  ): MediaMatch.ResolveId =
    id =>
      byId.getOrElse(id, Nil).map(p => if equivalent(target, p, sameSiteKm) then infoId(target) else infoId(p)).toSet ++
        (if own(id) then Set(infoId(target)) else Set.empty)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def equivalent(a: PlaceFacts, b: PlaceFacts, km: MediaConfig.SameSiteKm): Boolean =
    a.id == b.id || a.qid.exists(q => b.qid.contains(q)) ||
      (for la <- a.lat; oa <- a.lon; lb <- b.lat; ob <- b.lon
      yield distanceKm(la, oa, lb, ob).value <= km.value).getOrElse(false)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def distanceKm(lat1: Latitude, lon1: Longitude, lat2: Latitude, lon2: Longitude): DistanceKm =
    val r = 6371.0
    val (p1, p2) = (math.toRadians(lat1.value), math.toRadians(lat2.value))
    val dp = p2 - p1
    val dl = math.toRadians(lon2.value - lon1.value)
    val a = math.pow(math.sin(dp / 2), 2) + math.cos(p1) * math.cos(p2) * math.pow(math.sin(dl / 2), 2)
    DistanceKm(2 * r * math.asin(math.sqrt(a.min(1.0))))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def licenceKey(rec: MediaRecord): LicenceKey =
    rec.rights.fold(_ => LicenceKey("not open access"), r => LicenceKey(r.licence.id.value))
