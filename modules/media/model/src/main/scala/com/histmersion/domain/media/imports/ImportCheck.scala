package com.histmersion
package domain.media.imports

import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.problem.Problems
import domain.media.assets.{Asset, PictureTarget}
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

final case class ImportCheck(
    provider: Asset.Provider,
    target: PictureTarget,
    checked: Asset.Time,
    found: ImportCheck.Count,
    qid: Option[ImportCheck.Qid]
):
  private[imports] def same(other: ImportCheck): Boolean = provider == other.provider && target == other.target

object ImportCheck:
  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    def of(keys: Vector[Asset.Key]): Count = carry(keys.distinct.size)

  type Qid = Qid.T
  object Qid extends Newtype[String, Pure]:
    def valid(qid: Qid): Option[Qid] = Option.when(unwrap(qid).matches("Q[1-9][0-9]*"))(qid)

  type Targets = Targets.T
  object Targets extends Newtype[Long, Pure]:
    private[imports] def counted(n: Long): Targets = carry(n)
    private[imports] def rawOf(targets: Targets): Long = unwrap(targets)

  trait Repository:
    def checks(provider: Asset.Provider)(using ReadTx): Either[Problems, Vector[ImportCheck]]
    def providers(using ReadTx): Either[Problems, Vector[(Asset.Provider, Targets)]]
    def record(check: ImportCheck)(using WriteTx): Either[Problems, Unit]

  private[imports] def ordered(checks: Vector[ImportCheck]): Vector[ImportCheck] =
    checks.sortWith { (left, right) =>
      if left.target.word != right.target.word then left.target.word.compareTo(right.target.word) < 0
      else left.target.key.precedes(right.target.key)
    }
