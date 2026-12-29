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
    notInstalled: Vector[PluginsReport.Named],
    set: Option[PluginsReport.Installed]
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object PluginsReport:
  final case class Installed(
      digest: Digest,
      spiVersion: SpiVersion,
      mode: Mode,
      jars: Vector[Jar],
      dependencies: Vector[Dependency],
      kit: Option[Kit],
      linkedAt: Option[LinkedAt]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  object Installed:
    val emptyDigest: Digest = Digest("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855")

    def describe(set: Option[Installed]): Description = set.filter(_.jars.nonEmpty) match
      case None =>
        Description.of(s"first-party plugins only (digest ${set.fold(emptyDigest)(_.digest).shown.take(12)}…)")
      case Some(linked) =>
        val count = if linked.jars.size == 1 then "1 jar" else s"${linked.jars.size.toString} jars"
        val mode = linked.mode match
          case Mode.Native => "native"
          case Mode.Jvm    => "jvm"
        Description.of(
          s"${linked.digest.shown.take(12)}… · $count ($mode): ${linked.jars.map(_.file.shown).mkString(", ")}"
        )

    type Description = Description.T
    object Description extends Newtype[String, Pure]:
      private[Installed] def of(text: String): Description = carry(text)

  final case class Jar(file: File, sha256: Sha256, plugins: Vector[Id]) derives KindlingsJsonValueCodec, KindlingsSchema

  final case class Dependency(file: File, sha256: Sha256) derives KindlingsJsonValueCodec, KindlingsSchema

  enum Mode derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
    @named("native") case Native
    @named("jvm") case Jvm

  type Digest = Digest.T
  object Digest extends Newtype[String, Pure]
  type File = File.T
  object File extends Newtype[String, Pure]
  type Sha256 = Sha256.T
  object Sha256 extends Newtype[String, Pure]
  type Kit = Kit.T
  object Kit extends Newtype[String, Pure]
  type LinkedAt = LinkedAt.T
  object LinkedAt extends Newtype[String, Pure]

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
