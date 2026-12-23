package com.histmersion.config.settings

import com.histmersion.kernel.Secret
import com.histmersion.kernel.boundary.config.NewtypeConfig.given
import com.histmersion.util.settings.{Access, Setting}
import hearth.kindlings.sconfigderivation.ConfigReader
import org.ekrich.config.Config

final case class AccessConfig(
    apiKey: Option[Access.Written],
    trustedNetworks: Vector[Access.Written],
    authenticatedNetworks: Vector[Access.Written],
    refusedNetworks: Vector[Access.Written],
    proxyNetworks: Vector[Access.Written],
    hosts: Vector[Access.Written],
    origins: Vector[Access.Written]
) derives ConfigReader:
  def access: Either[Setting.Problem, Access] =
    for
      trusted <- AccessConfig.networks(trustedNetworks, Setting.Key("histmersion.auth.trusted-networks"))
      authenticated <- AccessConfig.networks(
        authenticatedNetworks,
        Setting.Key("histmersion.auth.authenticated-networks")
      )
      refused <- AccessConfig.networks(refusedNetworks, Setting.Key("histmersion.auth.refused-networks"))
      proxies <- AccessConfig.networks(proxyNetworks, Setting.Key("histmersion.auth.proxy-networks"))
    yield Access(
      trusted = trusted,
      authenticated = authenticated,
      refused = refused,
      proxies = proxies,
      hosts = hosts,
      origins = origins,
      key = apiKey.map(Secret(_)),
      delegate = None
    )

object AccessConfig:
  final case class Block(auth: AccessConfig) derives ConfigReader

  final case class Root(histmersion: Block) derives ConfigReader

  def access(root: Config): Either[Setting.Problem, Access] =
    ConfigReader[Root]
      .from(root.root)
      .left
      .map(_ => Setting.Problem.Malformed(Setting.Key("histmersion.auth")))
      .flatMap(_.histmersion.auth.access)

  private def networks(
      written: Vector[Access.Written],
      key: Setting.Key
  ): Either[Setting.Problem, Vector[Access.Network]] =
    val parsed = written.flatMap(_.network)
    Either.cond(parsed.length == written.length, parsed, Setting.Problem.Malformed(key))
