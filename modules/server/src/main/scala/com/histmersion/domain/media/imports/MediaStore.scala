package com.histmersion
package domain.media.imports

import com.histmersion.domain.media.assets.{AssetService, Known, ProviderAsset, Rights}
import com.histmersion.domain.catalogue.Place
import com.histmersion.domain.catalogue.places.Wikidata
import com.histmersion.domain.catalogue.places.ExternalIds
import com.histmersion.util.database.WritePermit
import com.histmersion.domain.Creator
import com.histmersion.lint.{tolerated, LintRule}

trait MediaStore:
  def known(
      provider: ImportService.Provider,
      keys: List[AssetService.ProviderKey]
  ): Map[AssetService.ProviderKey, Known]
  def save(
      a: ProviderAsset,
      firstTarget: (ImportService.TargetType, ImportService.TargetId)
  )(using WritePermit)(using Creator.New): (AssetService.AssetUid, Boolean)
  def refreshRights(uid: AssetService.AssetUid, r: Rights)(using WritePermit): Unit
  def link(
      uid: AssetService.AssetUid,
      targetType: ImportService.TargetType,
      targetId: ImportService.TargetId,
      role: AssetService.LinkRole,
      property: Option[AssetService.LinkProperty],
      item: Option[AssetService.LinkItem],
      rank: AssetService.LinkRank
  )(using WritePermit): Boolean
  def commonsCategory(placeId: Place.Id, category: ImportService.CommonsCategory, qid: Wikidata.Id)(using
      WritePermit
  ): Boolean
  def checked(
      provider: ImportService.Provider,
      targetType: ImportService.TargetType,
      targetId: ImportService.TargetId,
      found: ImportService.FoundCount,
      qid: Option[Wikidata.Id]
  )(using WritePermit): Unit

  def linkBasis(
      uid: AssetService.AssetUid,
      targetType: ImportService.TargetType,
      targetId: ImportService.TargetId,
      role: AssetService.LinkRole,
      property: Option[AssetService.LinkProperty],
      item: Option[AssetService.LinkItem],
      rank: AssetService.LinkRank,
      basis: Option[AssetService.LinkBasis]
  )(using WritePermit): Boolean =
    link(uid, targetType, targetId, role, property, item, rank)

  def placeFacts(ids: List[Place.Id]): Map[Place.Id, PlaceFacts] = Map.empty

  def mapPlacesNamed(keys: List[ImportService.PlaceKey]): Map[ImportService.PlaceKey, List[PlaceFacts]] = Map.empty

  def placeExternalIds(ids: List[Place.Id]): Map[Place.Id, Set[(ExternalIds.Scheme, ExternalIds.ExternalId)]] =
    Map.empty

  def pleiadesIds(ids: List[Place.Id]): Map[Place.Id, List[ExternalIds.ExternalId]] = Map.empty

  def mapPlacesWithIds(
      ids: List[(ExternalIds.Scheme, ExternalIds.ExternalId)]
  ): Map[(ExternalIds.Scheme, ExternalIds.ExternalId), List[PlaceFacts]] = Map.empty

object MediaStore:

  def apply(assets: AssetService, imports: ImportService): MediaStore = new MediaStore:
    def known(provider: ImportService.Provider, keys: List[AssetService.ProviderKey]) =
      assets.known(provider, keys)
    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    def save(a: ProviderAsset, firstTarget: (ImportService.TargetType, ImportService.TargetId))(using
        WritePermit
    )(using Creator.New) =
      assets.save(a, (AssetService.TargetType(firstTarget._1.value), AssetService.TargetId(firstTarget._2.value)))
    def refreshRights(uid: AssetService.AssetUid, r: Rights)(using WritePermit) = assets.refreshRights(uid, r)
    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    def link(
        uid: AssetService.AssetUid,
        targetType: ImportService.TargetType,
        targetId: ImportService.TargetId,
        role: AssetService.LinkRole,
        property: Option[AssetService.LinkProperty],
        item: Option[AssetService.LinkItem],
        rank: AssetService.LinkRank
    )(using WritePermit) =
      assets.link(
        uid,
        AssetService.TargetType(targetType.value),
        targetId,
        role,
        property,
        item,
        rank,
        None
      )
    def commonsCategory(placeId: Place.Id, category: ImportService.CommonsCategory, qid: Wikidata.Id)(using
        WritePermit
    ) =
      imports.commonsCategory(placeId, category, qid)
    def checked(
        provider: ImportService.Provider,
        targetType: ImportService.TargetType,
        targetId: ImportService.TargetId,
        found: ImportService.FoundCount,
        qid: Option[Wikidata.Id]
    )(using WritePermit) =
      imports.checked(provider, targetType, targetId, found, qid)
    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    override def linkBasis(
        uid: AssetService.AssetUid,
        targetType: ImportService.TargetType,
        targetId: ImportService.TargetId,
        role: AssetService.LinkRole,
        property: Option[AssetService.LinkProperty],
        item: Option[AssetService.LinkItem],
        rank: AssetService.LinkRank,
        basis: Option[AssetService.LinkBasis]
    )(using WritePermit) =
      assets.link(
        uid,
        AssetService.TargetType(targetType.value),
        targetId,
        role,
        property,
        item,
        rank,
        basis
      )
    override def placeFacts(ids: List[Place.Id]) = imports.placeFacts(ids)
    override def mapPlacesNamed(keys: List[ImportService.PlaceKey]) = imports.mapPlacesNamed(keys)
    override def placeExternalIds(ids: List[Place.Id]) = imports.placeExternalIds(ids)
    override def pleiadesIds(ids: List[Place.Id]) = imports.pleiadesIds(ids)
    override def mapPlacesWithIds(ids: List[(ExternalIds.Scheme, ExternalIds.ExternalId)]) =
      imports.mapPlacesWithIds(ids)
