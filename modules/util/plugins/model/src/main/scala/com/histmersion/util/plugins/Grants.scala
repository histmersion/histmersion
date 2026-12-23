package com.histmersion
package util.plugins

import kernel.Newtype
import plugin.api.{Files, Processes, Settings}
import util.http.Url

import io.github.iltotore.iron.constraint.any.Pure

final case class Grants(
    hosts: Vector[Url.Host],
    roots: Vector[Files.Root],
    tools: Vector[Processes.Tool],
    extensions: Vector[Grants.Extension],
    endpoints: Vector[Settings.Key] = Vector.empty,
    commands: Vector[Settings.Key] = Vector.empty
):
  def launches(command: Settings.Key): Grants.Lent = lent(commands.contains(command))

  def reaches(url: Url): Url.Coverage =
    url.host match
      case Some(host) if hosts.exists(host.within(_) == Url.Coverage.Within) => Url.Coverage.Within
      case Some(_) | None                                                    => Url.Coverage.Outside

  def opens(root: Files.Root): Grants.Lent = lent(roots.contains(root))

  def runs(tool: Processes.Tool): Grants.Lent = lent(tools.contains(tool))

  def admits(extension: Grants.Extension): Grants.Lent = lent(extensions.contains(extension))

  private def lent(granted: Boolean): Grants.Lent = if granted then Grants.Lent.Granted else Grants.Lent.Withheld

object Grants:
  def none: Grants = Grants(Vector.empty, Vector.empty, Vector.empty, Vector.empty)

  type Extension = Extension.T
  object Extension extends Newtype[String, Pure]:
    val SecretVaults: Extension = Extension("secret-vaults")
    val SourceCollections: Extension = Extension("source-collections")
    val EventCatalogues: Extension = Extension("event-catalogues")
    val GazetteerSources: Extension = Extension("gazetteer-sources")
    val SiteTypeRefiners: Extension = Extension("site-type-refiners")
    val MediaCollections: Extension = Extension("media-collections")
    val SourceFetchers: Extension = Extension("source-fetchers")
    val AiProviders: Extension = Extension("ai-providers")

  enum Lent derives CanEqual:
    case Granted, Withheld

  type Digest = Digest.T
  object Digest extends Newtype[String, Pure]

  enum Approval derives CanEqual:
    case Approved
    case Awaiting(digest: Digest)
