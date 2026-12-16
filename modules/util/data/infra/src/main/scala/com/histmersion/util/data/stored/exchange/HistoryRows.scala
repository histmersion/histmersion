package com.histmersion
package util.data.stored.exchange

import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import kernel.Newtype
import util.data.backup.Backup
import util.data.exchange.{Bundle, BundlePlan, History, Kind, MergePlanner, PlanQuestions, Report}
import util.database.{DatabaseProblem, Schema}
import util.identity.{Origin, Record}
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.dsl.*

private[data] object HistoryRows:
  final case class Header(
      id: Id[History.Merge],
      bundleId: Id[Bundle],
      bundleSha256: Bundle.Digest,
      fromInstance: Id[Origin],
      fromLabel: Option[Origin.Label],
      appliedAt: Bundle.Time,
      planHash: Option[MergePlanner.Hash],
      backup: Option[Backup.File],
      ledgerRows: Report.Count
  ):
    def model: History.Listing = History.Listing(
      this
        .into[History.Header]
        .withFieldComputed(_.from, value => Bundle.Instance(value.fromInstance, value.fromLabel))
        .transform,
      ledgerRows
    )

  object Header:
    type Columns = (
        (Id[History.Merge], Id[Bundle], Bundle.Digest),
        (Id[Origin], Option[Origin.Label], Bundle.Time),
        (Option[MergePlanner.Hash], Option[Backup.File], Report.Count)
    )
    def of(value: Columns): Header = value
      .into[Header]
      .withFieldRenamed(_._1._1, _.id)
      .withFieldRenamed(_._1._2, _.bundleId)
      .withFieldRenamed(_._1._3, _.bundleSha256)
      .withFieldRenamed(_._2._1, _.fromInstance)
      .withFieldRenamed(_._2._2, _.fromLabel)
      .withFieldRenamed(_._2._3, _.appliedAt)
      .withFieldRenamed(_._3._1, _.planHash)
      .withFieldRenamed(_._3._2, _.backup)
      .withFieldRenamed(_._3._3, _.ledgerRows)
      .transform

  final case class Entry(
      foreignUid: Id[Record],
      kind: Record.Kind,
      mergeId: Id[History.Merge],
      foreignRev: BundlePlan.Rev,
      localUid: Id[Record],
      localRevAfter: Option[BundlePlan.Rev],
      decision: PlanQuestions.Text,
      recordedAt: Bundle.Time
  ):
    def model: Either[Problems, History.Entry] =
      for
        owner <- Kind
          .fromRecord(kind)
          .toRight(NonEmptyVector.one(DatabaseProblem.Unreadable(Schema.Table("merge_ledger"), Schema.Column("kind"))))
        selected <- BundlePlan.Decision.values
          .find(value => decision == PlanQuestions.Text.lift.carried(Word.of(value)))
          .toRight(
            NonEmptyVector.one(DatabaseProblem.Unreadable(Schema.Table("merge_ledger"), Schema.Column("decision")))
          )
      yield this.into[History.Entry].withFieldConst(_.kind, owner).withFieldConst(_.decision, selected).transform

  object Entry:
    type Columns = (
        (Id[Record], Record.Kind, Id[History.Merge]),
        (BundlePlan.Rev, Id[Record], Option[BundlePlan.Rev]),
        (PlanQuestions.Text, Bundle.Time)
    )
    def of(value: Columns): Entry = value
      .into[Entry]
      .withFieldRenamed(_._1._1, _.foreignUid)
      .withFieldRenamed(_._1._2, _.kind)
      .withFieldRenamed(_._1._3, _.mergeId)
      .withFieldRenamed(_._2._1, _.foreignRev)
      .withFieldRenamed(_._2._2, _.localUid)
      .withFieldRenamed(_._2._3, _.localRevAfter)
      .withFieldRenamed(_._3._1, _.decision)
      .withFieldRenamed(_._3._2, _.recordedAt)
      .transform

  private object Word extends Newtype[String, Pure]:
    def of(value: BundlePlan.Decision): T = carry(value.toString)
