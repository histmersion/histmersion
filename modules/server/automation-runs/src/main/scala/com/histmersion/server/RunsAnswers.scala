package com.histmersion
package server

import api.kernel.problem.Problem as WireProblem
import domain.automation.activity.ActivityControllers
import domain.automation.agents.{
  AgentGateway,
  AgentStateControllers,
  AgentStateService,
  Engine,
  LeaseService,
  LentTools,
  RunControllers,
  RunDocuments,
  RunFault,
  RunOptions,
  RunPrograms,
  RunRead,
  RunService,
  RunSteps,
  RunToken,
  RunWording,
  StepJournal,
  Toolbox
}
import domain.automation.approvals.{ApprovalControllers, ApprovalService}
import domain.automation.models.{ModelClients, ModelWording}
import domain.automation.worklists.{QueueControllers, QueueItem}
import domain.kernel.problem.Problem
import kernel.boundary.text.Show.shown
import operations.registry.Answers
import util.jobs.RunJobs

final class RunsAnswers private (lower: Answers) extends Answers:
  def wire(problem: Problem): WireProblem = problem match
    case model: ModelClients.Problem          => ModelWording.problem(model)
    case problem: ApprovalControllers.Problem => ApprovalControllers.wire(problem)
    case problem: ActivityControllers.Refused => ActivityControllers.wire(problem)
    case problem: ApprovalService.Refused     =>
      val (kind, message) = problem match
        case ApprovalService.Refused.Missing(id) => (WireProblem.Case("Missing"), s"no approval ${id.shown}")
        case ApprovalService.Refused.Decided(id) =>
          (WireProblem.Case("Decided"), s"approval ${id.shown} is already decided")
        case ApprovalService.Refused.Unreadable(id) =>
          (WireProblem.Case("Unreadable"), s"approval ${id.shown} has an unreadable stored proposal")
        case ApprovalService.Refused.Unsupported(kind) =>
          (WireProblem.Case("Unsupported"), s"no transactional effect for approval kind ${kind.shown}")
        case ApprovalService.Refused.MissingRun =>
          (WireProblem.Case("MissingRun"), "a blocking approval needs its run and step")
        case ApprovalService.Refused.RunsUnavailable =>
          (WireProblem.Case("RunsUnavailable"), "approval run facts are unavailable")
      UtilAnswers.entry(WireProblem.Group("approval"), kind, UtilAnswers.text(message))
    case AgentStateService.Refused.Missing(key) =>
      UtilAnswers.entry(
        WireProblem.Group("agentState"),
        WireProblem.Case("Missing"),
        UtilAnswers.text(s"no agent state record key '${key.shown}'")
      )
    case AgentStateControllers.Problem.NotJson(value) =>
      UtilAnswers.entry(
        WireProblem.Group("agentState"),
        WireProblem.Case("NotJson"),
        UtilAnswers.text(s"value is not a JSON document the store can hold: ${value.shown.take(80)}")
      )
    case AgentStateControllers.Problem.LongNumber(most) =>
      UtilAnswers.entry(
        WireProblem.Group("agentState"),
        WireProblem.Case("LongNumber"),
        UtilAnswers.text(
          s"value holds a number of more than ${most.shown} digits written out in full (agents.state.number-digits)"
        )
      )
    case AgentStateControllers.Problem.TooLarge(most) =>
      UtilAnswers.entry(
        WireProblem.Group("agentState"),
        WireProblem.Case("TooLarge"),
        UtilAnswers.text(s"value is larger than ${most.shown} bytes as sent or as stored (agents.state.max-bytes)")
      )
    case QueueControllers.Problem.UnknownList(list) =>
      UtilAnswers.entry(
        WireProblem.Group("queue"),
        WireProblem.Case("UnknownList"),
        UtilAnswers.text(s"unknown queue list '${list.shown}' — one of: acquire, tasks, log")
      )
    case QueueControllers.Problem.AcquisitionList =>
      UtilAnswers.entry(
        WireProblem.Group("queue"),
        WireProblem.Case("AcquisitionList"),
        UtilAnswers.text("the acquisition list is listed and added to by acquire_list and acquire_add")
      )
    case QueueControllers.Problem.UnknownStatus(word) =>
      UtilAnswers.entry(
        WireProblem.Group("queue"),
        WireProblem.Case("UnknownStatus"),
        UtilAnswers.text(s"unknown queue item status '${word.shown}' (one of: open, done, note)")
      )
    case QueueControllers.Problem.UnknownActor(word) =>
      UtilAnswers.entry(
        WireProblem.Group("queue"),
        WireProblem.Case("UnknownActor"),
        UtilAnswers.text(s"unknown queue item actor '${word.shown}' (one of: person, agents)")
      )
    case QueueItem.Refused.Missing(id) =>
      UtilAnswers.entry(
        WireProblem.Group("queue"),
        WireProblem.Case("Missing"),
        UtilAnswers.text(s"no queue item id '${id.shown}'")
      )
    case QueueItem.Refused.BlankText =>
      UtilAnswers.entry(WireProblem.Group("queue"), WireProblem.Case("BlankText"), UtilAnswers.text("text: empty"))
    case token: RunToken.Refused                   => RunsAnswers.runToken(token)
    case run: RunDocuments.Refused                 => RunWording.document(run)
    case run: RunFault                             => RunWording.fault(run)
    case run: RunControllers.Refused               => RunWording.request(run)
    case run: RunOptions.Refused                   => RunWording.options(run)
    case run: RunPrograms.Refused                  => RunWording.program(run)
    case run: RunRead.Refused                      => RunWording.read(run)
    case run: Engine.Refused                       => RunWording.engine(run)
    case run: RunService.Refused                   => RunWording.state(run)
    case RunSteps.Refused.Declined(_, _, problems) =>
      UtilAnswers.entry(
        WireProblem.Group("run"),
        WireProblem.Case("AtStep"),
        UtilAnswers.text(problems.toVector.map(problem => wire(problem).text.shown).mkString("; "))
      )
    case run: RunSteps.Refused                      => RunWording.checkpoint(run)
    case run: StepJournal.Refused                   => RunWording.attempt(run)
    case run: LeaseService.Refused                  => RunWording.lease(run)
    case run: RunJobs.Refused                       => RunWording.stored(run)
    case lent: Toolbox.Refused                      => RunsAnswers.toolbox(lent)
    case AgentGateway.Refused.Undefined(definition) =>
      UtilAnswers.entry(
        WireProblem.Group("agent"),
        WireProblem.Case("Undefined"),
        UtilAnswers.text(s"the run token's agent '${definition.shown}' has no definition on this server")
      )
    case LentTools.Problem.Unrouted =>
      UtilAnswers.entry(
        WireProblem.Group("agent"),
        WireProblem.Case("Unrouted"),
        WireProblem.Text("the agent endpoint is /mcp/agent or /mcp/agent/<agent>")
      )
    case _ => lower.wire(problem)

object RunsAnswers:
  def apply(): RunsAnswers = new RunsAnswers(PersonalAnswers())

  import UtilAnswers.{entry, text}

  private def runToken(problem: RunToken.Refused): WireProblem =
    val group = WireProblem.Group("agent")
    problem match
      case RunToken.Refused.Unauthenticated =>
        entry(
          group,
          WireProblem.Case("Unauthenticated"),
          WireProblem.Text("the agent endpoint needs a live run token: Authorization: Bearer hmrt_…")
        )
      case RunToken.Refused.OtherAgent(holder, asked) =>
        entry(
          group,
          WireProblem.Case("OtherAgent"),
          text(s"the run token is ${holder.shown}'s, not ${asked.shown}'s")
        )

  private def toolbox(problem: Toolbox.Refused): WireProblem =
    val group = WireProblem.Group("agent")
    problem match
      case Toolbox.Refused.NotOffered(name, offered) =>
        entry(
          group,
          WireProblem.Case("NotOffered"),
          text(s"the tool ${name.shown} is not this agent's; it has: ${offered.map(_.shown).mkString(", ")}")
        )
      case Toolbox.Refused.Withheld(name) =>
        entry(
          group,
          WireProblem.Case("Withheld"),
          text(s"the tool ${name.shown} reads what the run's starter may not read")
        )
