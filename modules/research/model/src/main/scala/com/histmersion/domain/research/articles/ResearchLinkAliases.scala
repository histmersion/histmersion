package com.histmersion
package domain.research.articles

import domain.kernel.database.ReadTx
import domain.kernel.problem.Problems
import domain.media.assets.Asset
import domain.media.links.{AssetLink, LinkAliases}

import hearth.kindlings.optics.syntax.*

object ResearchLinkAliases:
  def apply(repository: Article.Repository, lower: LinkAliases): LinkAliases = Implementation(repository, lower)

  final private class Implementation(repository: Article.Repository, lower: LinkAliases) extends LinkAliases:
    def source(source: Asset.Source)(using ReadTx): Either[Problems, Asset.Source] = lower.source(source)

    def target(target: AssetLink.Target)(using ReadTx): Either[Problems, AssetLink.Target] = target.kind match
      case AssetLink.Kind.Article =>
        Slug.lift
          .parsed(target.key)
          .toOption
          .fold[Either[Problems, AssetLink.Target]](Right(target))(slug =>
            repository.canonical(slug).map(current => target.modify(_.key).setTo(AssetLink.Key.lift.carried(current)))
          )
      case AssetLink.Kind.Place | AssetLink.Kind.Event | AssetLink.Kind.Finding | AssetLink.Kind.Source =>
        lower.target(target)
