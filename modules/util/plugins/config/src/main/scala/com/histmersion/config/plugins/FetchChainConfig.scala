package com.histmersion.config.plugins

import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.config.NewtypeConfig.given
import com.histmersion.plugin.api.Registry
import com.histmersion.util.plugins.{CopyLimit, FetchOrder}
import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import io.github.iltotore.iron.constraint.any.Pure
import org.ekrich.config.Config

final case class FetchChainConfig(
    chain: FetchChainConfig.Chain,
    allowUnauthorised: FetchChainConfig.Allowance,
    download: FetchChainConfig.Download
) derives ConfigReader:
  def order: Vector[Registry.Id] = chain.ids
  def unauthorised: FetchOrder.Unauthorised = allowUnauthorised.unauthorised
  def largest: CopyLimit = download.maxBytes

object FetchChainConfig:
  final case class Download(maxBytes: CopyLimit) derives ConfigReader

  type Chain = Chain.T
  object Chain extends Newtype[String, Pure]:
    extension (chain: Chain)
      def ids: Vector[Registry.Id] =
        unwrap(chain).split(',').toVector.map(_.trim).filter(_.nonEmpty).distinct.map(Registry.Id.of)

  type Allowance = Allowance.T
  object Allowance extends Newtype[Boolean, Pure]:
    extension (allowance: Allowance)
      def unauthorised: FetchOrder.Unauthorised =
        if unwrap(allowance) then FetchOrder.Unauthorised.Allowed else FetchOrder.Unauthorised.Withheld

  final case class Root(histmersion: Block) derives ConfigReader

  final case class Block(acquire: FetchChainConfig) derives ConfigReader

  def settings(root: Config): Either[ConfigDecodingError, FetchChainConfig] =
    ConfigReader[Root].from(root.root).map(_.histmersion.acquire)
