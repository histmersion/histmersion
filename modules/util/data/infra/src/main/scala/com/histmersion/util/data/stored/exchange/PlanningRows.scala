package com.histmersion
package util.data.stored.exchange

import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import util.data.exchange.{BundlePlan, MergePlanner, PlanQuestions}
import util.database.{DatabaseProblem, Schema}
import util.identity.Record
import util.nonempty.NonEmptyVector

import io.scalaland.chimney.dsl.*

object PlanningRows:
  final case class Ledger(
      foreignUid: Id[Record],
      foreignRev: BundlePlan.Rev,
      localUid: Id[Record],
      localRevAfter: Option[BundlePlan.Rev]
  ):
    def entry: MergePlanner.LedgerEntry = this
      .into[MergePlanner.LedgerEntry]
      .withFieldRenamed(_.localUid, _.local)
      .withFieldComputed(_.revision, value => BundlePlan.Ledger(value.foreignRev, value.localRevAfter))
      .transform

  object Ledger:
    type Columns = ((Id[Record], BundlePlan.Rev), (Id[Record], Option[BundlePlan.Rev]))
    def of(value: Columns): Ledger = value
      .into[Ledger]
      .withFieldRenamed(_._1._1, _.foreignUid)
      .withFieldRenamed(_._1._2, _.foreignRev)
      .withFieldRenamed(_._2._1, _.localUid)
      .withFieldRenamed(_._2._2, _.localRevAfter)
      .transform

  final case class Decision(issueId: PlanQuestions.Id, decision: PlanQuestions.Text):
    def choice: Either[Problems, PlanQuestions.Choice] = PlanQuestions.Choice
      .read(decision)
      .left
      .map(_ =>
        NonEmptyVector.one(DatabaseProblem.Unreadable(Schema.Table("merge_decisions"), Schema.Column("decision")))
      )

  object Decision:
    type Columns = (PlanQuestions.Id, PlanQuestions.Text)
    def of(value: Columns): Decision = value
      .into[Decision]
      .withFieldRenamed(_._1, _.issueId)
      .withFieldRenamed(_._2, _.decision)
      .transform
