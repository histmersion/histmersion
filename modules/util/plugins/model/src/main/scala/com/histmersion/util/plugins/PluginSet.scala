package com.histmersion
package util.plugins

import domain.kernel.contribution.PluginContribution
import domain.kernel.problem.{Fault, Outcome, Problem as KernelProblem, Problems}
import kernel.{Newtype, Secret}
import plugin.api.{
  AiProvider,
  Credential,
  EventCatalogue,
  GazetteerSource,
  MediaCollection,
  Plugin,
  Registry,
  SecretVault,
  Settings,
  SiteTypeRefiner,
  SourceCollection,
  SourceFetcher
}

import io.github.iltotore.iron.constraint.any.Pure

final case class PluginSet(
    plugins: Vector[PluginSet.Entry],
    vaults: Vector[Staged.Contribution[SecretVault]],
    fetchers: Vector[Staged.Contribution[SourceFetcher]],
    credentials: Map[PluginSet.Held, Secret[SecretVault.Revealed]],
    notes: Vector[KernelProblem],
    collections: Vector[Staged.Contribution[SourceCollection]] = Vector.empty,
    catalogues: Vector[Staged.Contribution[EventCatalogue]] = Vector.empty,
    gazetteers: Vector[Staged.Contribution[GazetteerSource]] = Vector.empty,
    refiners: Vector[Staged.Contribution[SiteTypeRefiner]] = Vector.empty,
    media: Vector[Staged.Contribution[MediaCollection]] = Vector.empty,
    ai: Vector[Staged.Contribution[AiProvider]] = Vector.empty,
    access: Map[Plugin.Info.Id, PluginSet.Access] = Map.empty
):
  def status(plugin: Plugin.Info.Id): Option[PluginSet.Status] = plugins.find(_.info.id == plugin).map(_.status)

  def registered: Vector[Plugin.Info.Id] =
    plugins.collect { case PluginSet.Entry(info, PluginSet.Status.Registered) => info.id }

  def credential(plugin: Plugin.Info.Id, setting: Credential.Setting): Option[Secret[SecretVault.Revealed]] =
    credentials.get(PluginSet.Held(plugin, setting))

  def directory(known: KnownContributions): PluginContribution.Directory =
    def installed[A](kind: PluginContribution.Kind, contributions: Vector[Staged.Contribution[A]]) =
      contributions.map(c => KnownContributions.contributed(kind, c.id) -> KnownContributions.named(c.plugin))
    PluginContribution.Directory.of(
      installed = (installed(PluginContribution.Kind.Fetcher, fetchers) ++
        installed(PluginContribution.Kind.Collection, collections) ++
        installed(PluginContribution.Kind.Catalogue, catalogues) ++
        installed(PluginContribution.Kind.Gazetteer, gazetteers) ++
        installed(PluginContribution.Kind.Refiner, refiners) ++
        installed(PluginContribution.Kind.Media, media) ++
        installed(PluginContribution.Kind.Ai, ai) ++
        installed(PluginContribution.Kind.Vault, vaults)).toMap,
      known = known.plugins
    )

object PluginSet:
  def empty: PluginSet = PluginSet(Vector.empty, Vector.empty, Vector.empty, Map.empty, Vector.empty)

  final case class Entry(info: Plugin.Info, status: Status) derives CanEqual

  final case class Access(grants: Grants, settings: Settings)

  enum Status derives CanEqual:
    case Registered
    case Disabled
    case Failed(problems: Problems)

  final case class Held(plugin: Plugin.Info.Id, setting: Credential.Setting) derives CanEqual

  enum Rebuild derives CanEqual:
    case Everything
    case Only(plugins: Set[Plugin.Info.Id])

    private[plugins] def keeps(plugin: Plugin.Info.Id, previous: PluginSet): Boolean = this match
      case Everything    => false
      case Only(plugins) => !plugins.contains(plugin) && previous.status(plugin).isDefined

  enum Reference:
    case Revealed(value: Secret[SecretVault.Revealed])
    case Vault(vault: Registry.Id, reference: SecretVault.Reference)

  type Variable = Variable.T
  object Variable extends Newtype[String, Pure]

  trait Configuration:
    def order: Either[Problems, Vector[Plugin.Info.Id]]
    def configured: Vector[Plugin.Info.Id]
    def block(plugin: Plugin.Info, loader: ClassLoader): Either[Problems, Block]
    def grants(plugin: Plugin.Info, loader: ClassLoader): Either[Problems, Grants]
    def approval(plugin: Plugin.Info, loader: ClassLoader): Either[Problems, Grants.Approval]

  trait Block:
    def enabled: Either[Problems, Boolean]
    def unknown: Vector[Settings.Key]
    def settings: Settings
    def asked: Either[Problems, Map[Credential.Setting, Reference]]

  enum Problem extends KernelProblem derives CanEqual:
    case Unloadable(fault: Fault)
    case Duplicate(plugin: Plugin.Info.Id)
    case OtherSpi(plugin: Plugin.Info.Id, built: Plugin.Spi, host: Plugin.Spi)
    case Misnamed(plugin: Plugin.Info.Id)
    case Reserved(plugin: Plugin.Info.Id)
    case NotInstalled(plugin: Plugin.Info.Id)
    case UnclaimedSettings(plugin: Plugin.Info.Id)
    case UnknownSetting(plugin: Plugin.Info.Id, key: Settings.Key)
    case Unreadable(plugin: Plugin.Info.Id, key: Settings.Key)
    case NoReference(plugin: Plugin.Info.Id, key: Settings.Key)
    case Unset(plugin: Plugin.Info.Id, key: Settings.Key, variable: Variable)
    case Unpassable(plugin: Plugin.Info.Id, key: Settings.Key, variable: Variable)
    case Unapproved(plugin: Plugin.Info.Id, digest: Grants.Digest)
    case NoVault(plugin: Plugin.Info.Id, key: Settings.Key, vault: Registry.Id)
    case UnreadableOrder
    case UnreadableDefaults(plugin: Plugin.Info.Id)
    case UnreadableGrants(plugin: Plugin.Info.Id)

    def outcome: Outcome = this match
      case Unloadable(_) | Duplicate(_) | OtherSpi(_, _, _) | Misnamed(_) | Reserved(_)  => Outcome.Fault
      case UnreadableDefaults(_) | UnreadableGrants(_)                                   => Outcome.Fault
      case NotInstalled(_) | UnknownSetting(_, _) | Unreadable(_, _) | NoReference(_, _) => Outcome.Usage
      case Unset(_, _, _) | Unpassable(_, _, _) | NoVault(_, _, _) | UnreadableOrder     => Outcome.Usage
      case UnclaimedSettings(_)                                                          => Outcome.Usage
      case Unapproved(_, _)                                                              => Outcome.Refused
