package com.histmersion
package domain.automation.agents

import api.kernel.problem.Problem
import domain.automation.models.{Chain, ModelRef, ModelWording}
import kernel.Newtype
import kernel.boundary.text.Show.shown
import util.jobs.RunJobs

import io.github.iltotore.iron.constraint.any.Pure

import java.util.Locale

object RunWording:
  def skipped(role: AgentRole, passed: Chain.Passed, used: ModelRef): RunJobs.Warning =
    val reasons = passed.why match
      case Chain.Why.Unready(problems)     => problems.toVector.map(problem => ModelWording.line(problem).shown)
      case Chain.Why.Unavailable(problems) => problems.toVector.map(problem => ModelWording.line(problem).shown)
      case Chain.Why.Exhausted(problems)   => problems.toVector.map(problem => ModelWording.line(problem).shown)
      case Chain.Why.PlanOnly => Vector(s"${passed.model.wire.shown}: paid fallthrough is disabled for this role")
    RunJobs.Warning.lift.carried(
      Line.of(s"${role.name.shown}: passed over ${reasons.mkString("; ")}; used ${used.wire.shown}")
    )

  def options(problem: RunOptions.Refused): Problem = problem match
    case RunOptions.Refused.Unreadable =>
      entry(
        Problem.Case("Parameters"),
        "the run parameters must be an object with known option names and correctly typed values"
      )
    case RunOptions.Refused.UnknownRole(role) =>
      entry(Problem.Case("UnknownRole"), s"unknown model override role '${role.shown}'")
    case RunOptions.Refused.DuplicateRole(role) =>
      entry(Problem.Case("DuplicateRole"), s"repeated model override role '${role.name.shown}'")
    case RunOptions.Refused.NoModel(role) =>
      entry(Problem.Case("NoModel"), s"no usable model is configured for role '${role.name.shown}'")

  def program(problem: RunPrograms.Refused): Problem = problem match
    case RunPrograms.Refused.StarterMissing(run) =>
      entry(Problem.Case("StarterMissing"), s"run ${run.shown} has no usable starter identity")
    case RunPrograms.Refused.PipelineChanged(run, stored, current) =>
      entry(
        Problem.Case("PipelineChanged"),
        s"the pipeline for run ${run.shown} changed from version ${stored.shown} to ${current.shown}; start a new run"
      )

  def attempt(problem: StepJournal.Refused): Problem = problem match
    case StepJournal.Refused.ModelMissing(run) =>
      entry(Problem.Case("ModelMissing"), s"model usage for run ${run.shown} has no configured model")
    case StepJournal.Refused.NotRunning(run) =>
      entry(Problem.Case("NotRunning"), s"run ${run.shown} is not running")
    case StepJournal.Refused.Concurrent(run, seq) =>
      entry(Problem.Case("Concurrent"), s"checkpoint ${seq.shown} of run ${run.shown} has already advanced")
    case StepJournal.Refused.Unfinished(run, seq) =>
      entry(Problem.Case("Unfinished"), s"checkpoint ${seq.shown} of run ${run.shown} must finish before publication")
    case StepJournal.Refused.RepeatedMessage(run, seq) =>
      entry(
        Problem.Case("RepeatedMessage"),
        s"checkpoint ${seq.shown} of run ${run.shown} repeats a trace message number"
      )
    case StepJournal.Refused.MalformedError(run, seq) =>
      entry(
        Problem.Case("MalformedError"),
        s"the error for checkpoint ${seq.shown} of run ${run.shown} is not an entry document"
      )

  def checkpoint(problem: RunSteps.Refused): Problem = problem match
    case RunSteps.Refused.ApprovalsUnavailable =>
      entry(Problem.Case("ApprovalsUnavailable"), "the run has no approval store")
    case RunSteps.Refused.Reordered(seq, recorded, asked) =>
      entry(Problem.Case("Reordered"), s"checkpoint ${seq.shown} is '${recorded.shown}', not '${asked.shown}'")
    case RunSteps.Refused.CheckpointUnread(seq, name, why) =>
      entry(Problem.Case("CheckpointUnread"), s"checkpoint ${seq.shown} '${name.shown}' cannot be read: ${why.shown}")
    case RunSteps.Refused.ContinuationInvalid(seq, name) =>
      entry(
        Problem.Case("ContinuationInvalid"),
        s"saved progress for step ${seq.shown} '${name.shown}' cannot be resumed"
      )
    case RunSteps.Refused.Invalid(name, why) =>
      entry(Problem.Case("Invalid"), s"step '${name.shown}' exhausted its validation retries: ${why.shown}")
    case RunSteps.Refused.Declined(_, why, _) =>
      entry(Problem.Case("AtStep"), why.shown)
    case RunSteps.Refused.Unsettled(name) =>
      entry(Problem.Case("Unsettled"), s"step '${name.shown}' did not settle within its model handoff limit")

  def fault(problem: RunFault): Problem =
    entry(Problem.Case("Unexpected"), s"an unexpected run failure was logged as ${problem.id.shown}")

  def document(problem: RunDocuments.Refused): Problem = problem match
    case RunDocuments.Refused.NotStorable =>
      entry(Problem.Case("NotStorable"), "the run document is not valid durable JSON")

  private object Line extends Newtype[String, Pure]:
    private[RunWording] def of(text: String): T = carry(text)
  private def entry(name: Problem.Case, text: String): Problem =
    Problem(Problem.Group("run"), name, Problem.Text.lift.carried(Line.of(text)))

  def request(problem: RunControllers.Refused): Problem = problem match
    case RunControllers.Refused.UnknownOrigin(origin) =>
      entry(Problem.Case("UnknownOrigin"), s"unknown run origin '${origin.shown}'")
    case RunControllers.Refused.UnreadableTime(value) =>
      entry(
        Problem.Case("UnreadableTime"),
        s"unreadable time '${value.shown}'; use an ISO date, instant, or a duration such as 7d, 12h or 30m"
      )
    case RunControllers.Refused.InvertedTime => entry(Problem.Case("InvertedTime"), "since must be earlier than until")
    case RunControllers.Refused.UnknownStatus(status) =>
      entry(Problem.Case("UnknownStatus"), s"unknown run status '${status.shown}'")
    case RunControllers.Refused.Unavailable =>
      entry(
        Problem.Case("Unavailable"),
        "the server is not holding the agents lease; try again when agents are enabled and this instance owns execution"
      )
    case RunControllers.Refused.Budget     => entry(Problem.Case("Budget"), "run budgets must be non-negative")
    case RunControllers.Refused.Comparison =>
      entry(Problem.Case("Comparison"), "compare at least two distinct runs of the same pipeline on the same target")

  def read(problem: RunRead.Refused): Problem = problem match
    case RunRead.Refused.MissingCursor(id) =>
      entry(Problem.Case("MissingCursor"), s"run cursor ${id.shown} was not found")
    case RunRead.Refused.UnknownPipeline(pipeline) =>
      entry(Problem.Case("UnknownPipeline"), s"unknown run pipeline '${pipeline.shown}'")

  def engine(problem: Engine.Refused): Problem = problem match
    case Engine.Refused.UnknownPipeline(pipeline) =>
      entry(Problem.Case("UnknownPipeline"), s"no registered run program for '${pipeline.shown}'")
    case Engine.Refused.Interrupted => entry(Problem.Case("Interrupted"), "the run was interrupted before it completed")
    case Engine.Refused.Requested   => entry(Problem.Case("Requested"), "the run was paused on request")
    case Engine.Refused.Unstarted   => entry(Problem.Case("Unstarted"), "the run was paused before it started")
    case Engine.Refused.NotOwned(id) =>
      entry(Problem.Case("NotOwned"), s"run ${id.shown} is not executing under this holder")
    case Engine.Refused.NotNow(id, state, action) =>
      entry(
        Problem.Case("NotNow"),
        s"cannot ${action.toString.toLowerCase(Locale.ROOT)} run ${id.shown} while it is ${state.wire.shown}"
      )

  def lease(problem: LeaseService.Refused): Problem = problem match
    case LeaseService.Refused.Fenced(_) =>
      entry(Problem.Case("Fenced"), "the agents lease expired or changed holder; the operation was refused")

  def stored(problem: RunJobs.Refused): Problem = problem match
    case RunJobs.Refused.Missing(id)    => entry(Problem.Case("Missing"), s"run ${id.shown} was not found")
    case RunJobs.Refused.Concurrent(id) =>
      entry(Problem.Case("Concurrent"), s"run ${id.shown} changed concurrently; read it again")
    case RunJobs.Refused.Unreadable(id) =>
      entry(Problem.Case("Unreadable"), s"run ${id.shown} has an unreadable stored row; it was left untouched")

  def state(problem: RunService.Refused): Problem = problem match
    case RunService.Refused.Illegal(id, from, to) =>
      entry(Problem.Case("Illegal"), s"run ${id.shown} cannot move from ${from.wire.shown} to ${to.wire.shown}")
    case RunService.Refused.Unreadable(id, status) =>
      entry(Problem.Case("Unreadable"), s"run ${id.shown} has an unreadable stored status '${status.shown}'")
