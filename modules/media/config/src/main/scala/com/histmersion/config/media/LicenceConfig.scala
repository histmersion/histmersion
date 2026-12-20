package com.histmersion
package config.media

import domain.kernel.rights.Licence
import domain.media.assets.Asset
import domain.media.imports.{ImportProvider, LicencePolicy}
import kernel.boundary.config.NewtypeConfig.given

import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import org.ekrich.config.Config

final case class LicenceConfig(
    commons: LicenceConfig.Collection,
    depicts: LicenceConfig.Collection,
    met: LicenceConfig.Collection,
    cleveland: LicenceConfig.Collection,
    aic: LicenceConfig.Collection,
    loc: LicenceConfig.Collection,
    pleiades: LicenceConfig.Collection,
    openContext: LicenceConfig.Collection,
    smithsonian: LicenceConfig.Collection,
    europeana: LicenceConfig.Collection,
    collections: LicenceConfig.Collections
) derives ConfigReader:
  def licences(provider: ImportProvider): Licence.AllowList =
    Vector(
      ImportProvider.Name("wikidata") -> commons,
      ImportProvider.Name("depicts") -> depicts,
      ImportProvider.Name("met") -> met,
      ImportProvider.Name("cleveland") -> cleveland,
      ImportProvider.Name("aic") -> aic,
      ImportProvider.Name("loc") -> loc,
      ImportProvider.Name("pleiades") -> pleiades,
      ImportProvider.Name("opencontext") -> openContext,
      ImportProvider.Name("smithsonian") -> smithsonian,
      ImportProvider.Name("europeana") -> europeana
    ).collectFirst { case (name, collection) if name == provider.name => collection.licences }
      .getOrElse(collections.perCollection.getOrElse(provider.check, collections.licences))

  def policy(provider: ImportProvider): LicencePolicy = LicencePolicy.of(licences(provider))

object LicenceConfig:
  final case class Collection(licences: Licence.AllowList) derives ConfigReader
  final case class Collections(licences: Licence.AllowList, perCollection: Map[Asset.Provider, Licence.AllowList])
      derives ConfigReader
  final case class Block(media: LicenceConfig) derives ConfigReader
  final case class Root(histmersion: Block) derives ConfigReader

  def settings(root: Config): Either[ConfigDecodingError, LicenceConfig] =
    ConfigReader[Root].from(root.root).map(_.histmersion.media)
