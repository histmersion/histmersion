package com.histmersion
package domain.automation.stored

import domain.automation.managers.Manager
import domain.automation.subjects.Approval
import domain.kernel.problem.Problems
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.Strict.given
import util.database.{DatabaseProblem, Schema}
import util.nonempty.NonEmptyVector

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonReaderException}
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import io.scalaland.chimney.dsl.*

final private[automation] case class HoldDocument(
    until: Option[Manager.Item.Hold.Until],
    untilSource: Option[Manager.Item.Hold.Source],
    reason: Option[Manager.Item.Hold.Reason],
    hint: Option[Manager.Hint.Id],
    untilApproval: Option[Approval.Id],
    focus: Option[Manager.Item.Hold.Focus]
) derives KindlingsJsonValueCodec:
  def domain: Manager.Item.Hold =
    this
      .into[Manager.Item.Hold]
      .withFieldComputed(_.reason, _.reason.getOrElse(Manager.Item.Hold.Reason("")))
      .transform

private[automation] object HoldDocument:
  def of(hold: Manager.Item.Hold): HoldDocument =
    hold.into[HoldDocument].withFieldComputed(_.reason, held => Some(held.reason)).transform

  def written(hold: Manager.Item.Hold): String = writeToString(of(hold))

  def read(document: String): Either[Problems, Manager.Item.Hold] =
    try Option(readFromString[HoldDocument](document)).map(_.domain).toRight(unreadable)
    catch case _: JsonReaderException => Left(unreadable)

  private def unreadable: Problems =
    NonEmptyVector.one(DatabaseProblem.Unreadable(Schema.Table("manager_items"), Schema.Column("hold")))
