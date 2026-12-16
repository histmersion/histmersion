package com.histmersion
package util.data.exchange

import api.data.exchange.MergeHistory as WireHistory
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import operations.registry.Answers
import util.nonempty.NonEmptyVector
import util.runtime.Live

import scala.caps.SharedCapability

final class HistoryControllers(history: History, settings: Live[History.Settings], answers: Answers)
    extends SharedCapability:
  private val encoding = MergeEncoding.Historical(answers)

  def read(query: WireHistory.Read)(using Granted.SettingsRead): Either[Problems, WireHistory.View] =
    query.action.getOrElse(WireHistory.Action.List) match
      case WireHistory.Action.List => list(query.limit).map(WireHistory.View.List(_))
      case WireHistory.Action.Show =>
        query.id.toRight(NonEmptyVector.one(History.Refused.BlankReference)).flatMap(show).map(WireHistory.View.Show(_))
      case WireHistory.Action.Ledger =>
        ledger(WireHistory.Query(uid = query.uid, merge = query.id, limit = query.limit))
          .map(WireHistory.View.Ledger(_))

  def list(limit: Option[WireHistory.Limit])(using Granted.SettingsRead): Either[Problems, WireHistory.Listing] =
    size(limit, settings.current.listLimit)
      .flatMap(history.list)
      .map(rows => WireHistory.Listing(rows.map(encoding.info)))

  def show(reference: WireHistory.Reference)(using Granted.SettingsRead): Either[Problems, WireHistory.Detail] =
    for
      value <- History.Reference.read(PlanQuestions.Text.lift.carried(reference))
      prefix <- History.Reference.prefix(value)
      detail <- history.show(prefix)
      result <- encoding.detail(detail)
    yield result

  def ledger(query: WireHistory.Query)(using Granted.SettingsRead): Either[Problems, WireHistory.Ledger] =
    for
      uid <- reference(query.uid)
      selected <- reference(query.merge)
      merge <- selected.fold[Either[Problems, Option[History.Query.Merge]]](Right(None))(value =>
        History.Query.Merge.of(value).map(Some(_))
      )
      limit <- size(query.limit, settings.current.ledgerLimit)
      result <- history.ledger(History.Query(uid, merge, limit))
    yield encoding.ledger(result)

  private def reference(value: Option[WireHistory.Reference]): Either[Problems, Option[History.Reference]] = value match
    case None        => Right(None)
    case Some(value) => History.Reference.read(PlanQuestions.Text.lift.carried(value)).map(Some(_))

  private def size(value: Option[WireHistory.Limit], default: Bundle.PageSize): Either[Problems, Bundle.PageSize] =
    value.fold[Either[Problems, Bundle.PageSize]](Right(default))(value =>
      Bundle.PageSize.lift.parsed(value).left.map(_ => NonEmptyVector.one(History.Refused.InvalidLimit))
    )
