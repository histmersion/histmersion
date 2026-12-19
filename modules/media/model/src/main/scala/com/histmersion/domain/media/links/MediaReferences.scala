package com.histmersion
package domain.media.links

import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import domain.media.assets.Asset
import kernel.Newtype
import util.identity.Record

import io.github.iltotore.iron.constraint.any.Pure

trait MediaReferences:
  def renamed(from: Asset.Source, to: Asset.Source, at: Asset.Time)(using
      WriteTx
  ): Either[Problems, MediaReferences.Renamed]
  def report(source: Asset.Source, keys: Set[Asset.Source])(using ReadTx): Either[Problems, MediaReferences.Report]
  def deleting(source: Asset.Source, keys: Set[Asset.Source], at: Asset.Time)(using WriteTx): Either[Problems, Unit]

object MediaReferences:
  trait Import:
    def source(uid: Id[Record]): Either[Problems, Option[Asset.Source]]
    def target(kind: AssetLink.Kind, uid: Id[Record]): Either[Problems, Option[AssetLink.Key]]

  trait Exchange:
    def source(key: Asset.Source): Either[Problems, Option[Id[Record]]]
    def target(target: AssetLink.Target): Either[Problems, Option[Id[Record]]]
    def sourceUids(keys: Set[Asset.Source]): Either[Problems, Map[Asset.Source, Id[Record]]] =
      keys.toVector.foldLeft[Either[Problems, Map[Asset.Source, Id[Record]]]](Right(Map.empty))((done, key) =>
        done.flatMap(found => source(key).map(_.fold(found)(uid => found + (key -> uid))))
      )

  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    private[media] def of(count: Int): Count = carry(count)

  final case class Renamed(findings: Count, sources: Count)
  final case class Report(assets: Count, owned: Count, incoming: Count)
