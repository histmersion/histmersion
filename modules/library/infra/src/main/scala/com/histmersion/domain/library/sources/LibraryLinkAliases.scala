package com.histmersion
package domain.library.sources

import domain.kernel.database.ReadTx
import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.library.findings.Finding
import domain.media.assets.Asset
import domain.media.links.{AssetLink, LinkAliases}

import hearth.kindlings.optics.syntax.*

final class LibraryLinkAliases(repository: Source.Repository, lower: LinkAliases) extends LinkAliases:
  def source(source: Asset.Source)(using ReadTx): Either[Problems, Asset.Source] =
    Citekey.lift
      .parsed(source)
      .toOption
      .fold[Either[Problems, Asset.Source]](Right(source))(key =>
        repository.renamed(key).map(_.fold(source)(Asset.Source.lift.carried(_)))
      )

  def target(target: AssetLink.Target)(using ReadTx): Either[Problems, AssetLink.Target] = target.kind match
    case AssetLink.Kind.Source =>
      source(Asset.Source.lift.carried(target.key)).map(key =>
        target.modify(_.key).setTo(AssetLink.Key.lift.carried(key))
      )
    case AssetLink.Kind.Finding =>
      val finding: Finding.Id = Finding.Id.lift.carried(target.key)
      Finding.Id
        .source(finding)
        .fold[Either[Problems, AssetLink.Target]](Right(target))(key =>
          repository
            .renamed(key)
            .map(
              _.flatMap(current => finding.renamed(from = key, to = current))
                .fold(target)(current => target.modify(_.key).setTo(AssetLink.Key.lift.carried(current)))
            )
        )
    case AssetLink.Kind.Place | AssetLink.Kind.Event | AssetLink.Kind.Article => lower.target(target)
