package com.histmersion
package domain.media.links

import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.problem.Problems
import domain.media.assets.Asset
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

trait MediaReferences:
  def renamed(from: Asset.Source, to: Asset.Source, at: Asset.Time)(using
      WriteTx
  ): Either[Problems, MediaReferences.Renamed]
  def report(source: Asset.Source, keys: Set[Asset.Source])(using ReadTx): Either[Problems, MediaReferences.Report]
  def deleting(source: Asset.Source, keys: Set[Asset.Source], at: Asset.Time)(using WriteTx): Either[Problems, Unit]

object MediaReferences:
  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    private[media] def of(count: Int): Count = carry(count)

  final case class Renamed(findings: Count, sources: Count)
  final case class Report(assets: Count, owned: Count, incoming: Count)
