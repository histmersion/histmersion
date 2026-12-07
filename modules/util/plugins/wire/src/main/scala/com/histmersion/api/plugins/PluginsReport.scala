package com.histmersion.api.plugins

import com.histmersion.api.kernel.WireConfig.given
import com.histmersion.api.kernel.problem.Problem
import com.histmersion.kernel.boundary.text.Show.shown
import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

final case class PluginsReport(
    spiVersion: PluginsReport.SpiVersion,
    plugins: Vector[PluginsReport.Entry],
    warnings: Vector[Problem]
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
  type State = State.T
  object State extends Newtype[String, Pure]:
    val registered: State = State("registered")
    val disabled: State = State("disabled")
    val failed: State = State("failed")
  type Provides = Provides.T
  object Provides extends Newtype[String, Pure]:
    def contribution(kind: Kind, id: Id): Provides =
      val prefix = kind match
        case Kind.Vault      => "secret-vault"
        case Kind.Fetcher    => "source-fetcher"
        case Kind.Collection => "source-collection"
        case Kind.Catalogue  => "event-catalogue"
        case Kind.Gazetteer  => "gazetteer-source"
      carry(s"$prefix:${id.shown}")

  enum Kind:
    case Vault, Fetcher, Collection, Catalogue, Gazetteer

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
