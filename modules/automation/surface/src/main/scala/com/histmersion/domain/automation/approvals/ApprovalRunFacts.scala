package com.histmersion
package domain.automation.approvals

import domain.automation.agents.RunService
import domain.automation.subjects.{AgentRun, Subject}
import domain.kernel.problem.Problems
import kernel.Newtype
import kernel.boundary.text.Show.shown

import io.github.iltotore.iron.constraint.any.Pure

final class ApprovalRunFacts(runs: RunService) extends ApprovalService.Runs:
  def facts(ids: Set[AgentRun.Id]): Either[Problems, Map[AgentRun.Id, ApprovalService.RunContext]] =
    if ids.isEmpty then Right(Map.empty)
    else
      runs.listed.map(_.flatMap { record =>
        val id = ApprovalRunFacts.id(record)
        Option.when(ids(id))(
          id -> ApprovalService.RunContext(
            goal = record.row.specification.goal.map(Subject.lift.carried(_)),
            manager = record.row.specification.manager.map(Subject.lift.carried(_))
          )
        )
      }.toMap)

object ApprovalRunFacts:
  def id(record: RunService.Record): AgentRun.Id = AgentRun.Id.lift.carried(Text.of(record.row.id.shown))

  private object Text extends Newtype[String, Pure]:
    private[ApprovalRunFacts] def of(value: String): T = carry(value)
