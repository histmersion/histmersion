package com.histmersion
package domain.automation.models

import api.kernel.problem.Problem as WireProblem
import kernel.Newtype
import kernel.boundary.text.Show.shown

import io.github.iltotore.iron.constraint.any.Pure

object ModelWording:
  def problem(problem: ModelClients.Problem): WireProblem = problem match
    case ModelClients.Problem.Unknown(ref, known) =>
      entry(
        WireProblem.Case("UnknownProvider"),
        Line.of(s"${wire(ref)}: no AI provider '${ref.provider.shown}' (one of: ${known.map(_.shown).mkString(", ")})")
      )
    case ModelClients.Problem.SwitchedOff(ref, plugin) =>
      entry(
        WireProblem.Case("SwitchedOff"),
        Line.of(
          s"${wire(ref)}: the ${ref.provider.shown} provider is switched off (histmersion.plugins.${plugin.shown}.enabled = false)"
        )
      )
    case ModelClients.Problem.PlanOutsideLoopback(ref) =>
      entry(
        WireProblem.Case("PersonalPlan"),
        Line.of(
          s"${wire(ref)}: a provider that spends the person's own plan runs only while the server listens on loopback"
        )
      )
    case ModelClients.Problem.Failed(ref, failure) =>
      entry(WireProblem.Case("Failed"), Line.of(s"the call to ${wire(ref)} failed: ${said(ref.provider, failure)}"))
    case ModelClients.Problem.Unready(ref, failure) =>
      entry(WireProblem.Case("Unready"), Line.of(said(ref.provider, failure)))
    case ModelClients.Problem.Limited(ref, retryAfter) =>
      entry(
        WireProblem.Case("Limited"),
        Line.of(
          s"${wire(ref)}: the provider's plan has reached its limit" +
            retryAfter.fold("")(seconds => s"; retry after ${seconds.shown} s")
        )
      )
    case ModelClients.Problem.LimitedUntil(ref, resetsAt) =>
      entry(
        WireProblem.Case("Limited"),
        Line.of(s"${wire(ref)}: the provider's plan has reached its limit; it resets at ${resetsAt.shown} (epoch s)")
      )
    case ModelClients.Problem.Unlisted(provider, failure) =>
      entry(
        WireProblem.Case("Unlisted"),
        Line.of(s"${provider.shown} could not list its models: ${said(provider, failure)}")
      )

  def undecoded(problem: ToolLoop.Problem): WireProblem = problem match
    case ToolLoop.Problem.Undecoded(decoding, ended, began) =>
      val what = decoding match
        case Answer.Decoding.NotSchema              => "the answer is not the JSON the schema asks for"
        case Answer.Decoding.Mismatch(path, reason) =>
          s"the answer does not match the schema at ${path.shown}: ${reason.shown}"
        case Answer.Decoding.NotJson(reason) => s"the answer is not valid JSON: ${reason.shown}"
      entry(
        WireProblem.Case("Undecoded"),
        Line.of(
          what + ended.fold("")(finish => s" (${finished(finish).shown})") +
            began.fold("")(text => s" — the answer began: ${text.shown}")
        )
      )

  def finished(finish: ToolLoop.Finish): WireProblem.Text = finish match
    case ToolLoop.Finish.Answered       => WireProblem.Text("answered")
    case ToolLoop.Finish.IterationLimit => WireProblem.Text("iteration limit")
    case ToolLoop.Finish.TokenLimit     => WireProblem.Text("token limit")
    case ToolLoop.Finish.Forced(reason) => WireProblem.Text.lift.carried(reason)

  def named(ref: ModelRef): WireProblem.Text = WireProblem.Text.lift.carried(Line.of(wire(ref)))

  private def wire(ref: ModelRef): String = s"${ref.provider.shown}:${ref.model.shown}"

  private def said(provider: ModelRef.Provider, failure: ModelClients.Failure): String = failure match
    case ModelClients.Failure.Unset(setting)                => s"histmersion.${setting.shown} is not set"
    case ModelClients.Failure.Unusable(setting, reason)     => s"histmersion.${setting.shown} ${reason.shown}"
    case ModelClients.Failure.Unsupported(reason)           => reason.shown
    case ModelClients.Failure.Answered(url, status, reason) =>
      s"${provider.shown} answered HTTP ${status.shown} at ${url.shown} — ${reason.shown.take(saidChars)}"
    case ModelClients.Failure.Unreadable(url, reason) =>
      s"${provider.shown}'s answer at ${url.shown} is not JSON — ${reason.shown}"
    case ModelClients.Failure.Unreachable(url, reason) => s"cannot reach ${url.shown} — ${reason.shown}"
    case ModelClients.Failure.Ungranted(url)           =>
      s"${url.shown} is outside the plugin's granted endpoints; nothing was sent"
    case ModelClients.Failure.UngrantedCommand(setting) =>
      s"histmersion.${setting.shown} names no program the plugin's commands grant lists; nothing was started"
    case ModelClients.Failure.Unlaunched(setting, reason) =>
      s"cannot run the program histmersion.${setting.shown} names — ${reason.shown}"
    case ModelClients.Failure.Overran(setting, seconds) =>
      s"the program histmersion.${setting.shown} names did not finish within ${seconds.shown} s"

  private def saidChars: Int = 200

  private def entry(kind: WireProblem.Case, line: Line): WireProblem =
    WireProblem(WireProblem.Group("model"), kind, WireProblem.Text.lift.carried(line))

  private type Line = Line.T
  private object Line extends Newtype[String, Pure]:
    private[ModelWording] def of(text: String): T = carry(text)
