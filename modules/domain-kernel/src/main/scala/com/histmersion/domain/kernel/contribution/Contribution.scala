package com.histmersion.domain.kernel.contribution

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure

final case class Contribution(kind: Contribution.Kind, id: Contribution.Id) derives CanEqual

object Contribution:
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
    def standing(contribution: Contribution): Standing

  object Directory:
    def of(installed: Map[Contribution, Plugin], known: Map[Contribution, Plugin]): Directory =
      contribution =>
        installed
          .get(contribution)
          .map(Standing.Installed(_))
          .orElse(known.get(contribution).map(Standing.Known(_)))
          .getOrElse(Standing.NotInstalled)
