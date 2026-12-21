package com.histmersion
package api.automation.models

import api.kernel.operation.{
  Catalogue,
  Exchange,
  Input,
  Operation,
  Output,
  Permission,
  Rationale,
  Requires,
  Surface,
  Surfaces
}
import util.nonempty.NonEmptyVector

sealed trait QuotaGuardOperations[I, O]

object QuotaGuardOperations extends Catalogue[QuotaGuardOperations]:
  case object Claude
      extends QuotaGuardOperations[QuotaGuardInfo, QuotaGuardInfo.Reply]
      with Requires[Permission.SettingsWrite]

  def operations: Vector[Catalogue.Declared[QuotaGuardOperations, ?, ?]] = Vector(declare(Claude))

  def operation[I, O](declared: QuotaGuardOperations[I, O]): Operation[I, O] = declared match
    case Claude =>
      Operation(
        id = Operation.Id("agent_quota_claude"),
        summary =
          Operation.Summary("record Claude plan readings and tell the reporting session whether it may continue"),
        surfaces = Surfaces.Only(
          NonEmptyVector.one(Surface.Rest),
          Rationale("a runtime report authenticated by a run token or a settings writer")
        ),
        exchange = Exchange.post(
          Input.body(Operation.json[QuotaGuardInfo]).at("api", "agents", "quota", "claude"),
          Output.body(Operation.json[QuotaGuardInfo.Reply])
        )
      )
