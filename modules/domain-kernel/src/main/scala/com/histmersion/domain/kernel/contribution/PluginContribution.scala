package com.histmersion
package domain.kernel.contribution

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

final case class PluginContribution(kind: PluginContribution.Kind, id: PluginContribution.Id) derives CanEqual

object PluginContribution:
  enum Kind derives CanEqual:
    case Fetcher, Collection, Catalogue, Gazetteer, Refiner, Media, Ai, Vault

  type Id = Id.T
  object Id extends Newtype[String, Pure]

  type Plugin = Plugin.T
  object Plugin extends Newtype[String, Pure]

  enum Standing derives CanEqual:
    case Installed(plugin: Plugin)
    case Known(plugin: Plugin)
    case NotInstalled

  trait Directory:
    def standing(contribution: PluginContribution): Standing

  object Directory:
    def of(installed: Map[PluginContribution, Plugin], known: Map[PluginContribution, Plugin]): Directory =
      contribution =>
        installed
          .get(contribution)
          .map(Standing.Installed(_))
          .orElse(known.get(contribution).map(Standing.Known(_)))
          .getOrElse(Standing.NotInstalled)
