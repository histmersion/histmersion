package com.histmersion
package api.plugins

import api.kernel.problem.Problem
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given
import kernel.boundary.text.Show.shown

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterderivation.annotations.named
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

final case class PluginsReport(
    spiVersion: PluginsReport.SpiVersion,
    plugins: Vector[PluginsReport.Entry],
    warnings: Vector[Problem],
    notInstalled: Vector[PluginsReport.Named]
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object PluginsReport:
  type SpiVersion = SpiVersion.T
  object SpiVersion extends Newtype[Int, Pure]
  type Id = Id.T
  object Id extends Newtype[String, Pure]
  type Version = Version.T
  object Version extends Newtype[String, Pure]
  type Enabled = Enabled.T
  object Enabled extends Newtype[Boolean, Pure]
  enum State derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
    @named("registered") case Registered
    @named("disabled") case Disabled
    @named("failed") case Failed

    def wire: State.Wire = this match
      case Registered => State.Wire("registered")
      case Disabled   => State.Wire("disabled")
      case Failed     => State.Wire("failed")

  object State:
    type Wire = Wire.T
    object Wire extends Newtype[String, Pure]
  type Provides = Provides.T
  object Provides extends Newtype[String, Pure]:
    def contribution(kind: Kind, id: Id): Provides =
      val prefix = kind match
        case Kind.Vault      => "secret-vault"
        case Kind.Fetcher    => "source-fetcher"
        case Kind.Collection => "source-collection"
        case Kind.Catalogue  => "event-catalogue"
        case Kind.Gazetteer  => "gazetteer-source"
        case Kind.Refiner    => "site-type-refiner"
        case Kind.Media      => "media-collection"
        case Kind.Ai         => "ai-provider"
      carry(s"$prefix:${id.shown}")

  enum Kind:
    case Vault, Fetcher, Collection, Catalogue, Gazetteer, Refiner, Media, Ai

  enum Where derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
    @named("plugins-order") case Order
    @named("settings-block") case Settings
    @named("fetch-chain") case FetchChain
    @named("model-chain") case ModelChain

    private[plugins] def word: String = this match
      case Order      => "plugins.order"
      case Settings   => "a settings block"
      case FetchChain => "the acquisition chain"
      case ModelChain => "a model chain"

  final case class Named(id: Id, where: Vector[Where]) derives KindlingsJsonValueCodec, KindlingsSchema

  final case class Entry(
      id: Id,
      version: Version,
      spiVersion: SpiVersion,
      enabled: Enabled,
      state: State,
      provides: Vector[Provides],
      errors: Vector[Problem]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema
