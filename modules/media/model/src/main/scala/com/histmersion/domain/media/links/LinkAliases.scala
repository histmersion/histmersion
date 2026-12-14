package com.histmersion
package domain.media.links

import domain.kernel.database.ReadTx
import domain.kernel.problem.Problems
import domain.media.assets.Asset

trait LinkAliases:
  def source(source: Asset.Source)(using ReadTx): Either[Problems, Asset.Source]
  def target(target: AssetLink.Target)(using ReadTx): Either[Problems, AssetLink.Target]

object LinkAliases:
  trait Memory[S]:
    def source(state: S, source: Asset.Source): Either[Problems, Asset.Source]
    def target(state: S, target: AssetLink.Target): Either[Problems, AssetLink.Target]

  final class Known[S](sources: Map[Asset.Source, Asset.Source], targets: Map[AssetLink.Target, AssetLink.Target])
      extends LinkAliases,
        Memory[S]:
    def source(source: Asset.Source)(using ReadTx): Either[Problems, Asset.Source] = Right(
      sources.getOrElse(source, source)
    )
    def target(target: AssetLink.Target)(using ReadTx): Either[Problems, AssetLink.Target] = Right(
      targets.getOrElse(target, target)
    )
    def source(state: S, source: Asset.Source): Either[Problems, Asset.Source] = Right(
      sources.getOrElse(source, source)
    )
    def target(state: S, target: AssetLink.Target): Either[Problems, AssetLink.Target] = Right(
      targets.getOrElse(target, target)
    )
