package com.histmersion.server

import com.histmersion.api.kernel.problem.Problem as WireProblem
import com.histmersion.domain.kernel.problem.Problem
import com.histmersion.operations.grant.Grant
import com.histmersion.operations.registry.{Answers, Undecodable}
import com.histmersion.util.settings.{Access, Setting}

final class ServerAnswers extends Answers:
  def wire(problem: Problem): WireProblem = problem match
    case Grant.Problem.NotPermitted(_, _) =>
      ServerAnswers.entry(
        WireProblem.Group("grant"),
        WireProblem.Case("NotPermitted"),
        WireProblem.Text("the request is not permitted to do this")
      )
    case Undecodable(_, failure)  => ServerAnswers.undecodable(failure)
    case access: Access.Problem   => ServerAnswers.access(access)
    case setting: Setting.Problem => ServerAnswers.setting(setting)
    case _                        =>
      ServerAnswers.entry(
        WireProblem.Group("server"),
        WireProblem.Case("Unclassified"),
        WireProblem.Text("the server met a problem it has no words for")
      )

object ServerAnswers:
  private def entry(group: WireProblem.Group, problemCase: WireProblem.Case, text: WireProblem.Text): WireProblem =
    WireProblem(group, problemCase, text)

  private def undecodable(failure: Undecodable.Failure): WireProblem =
    val group = WireProblem.Group("request")
    failure match
      case Undecodable.Failure.Missing =>
        entry(
          group,
          WireProblem.Case("Missing"),
          WireProblem.Text("a part of the request the operation needs is missing")
        )
      case Undecodable.Failure.Repeated =>
        entry(group, WireProblem.Case("Repeated"), WireProblem.Text("a part of the request given once is repeated"))
      case Undecodable.Failure.Mismatched =>
        entry(group, WireProblem.Case("Mismatched"), WireProblem.Text("a part of the request is not what it should be"))
      case Undecodable.Failure.Unreadable =>
        entry(group, WireProblem.Case("Unreadable"), WireProblem.Text("a part of the request cannot be read"))
      case Undecodable.Failure.Invalid =>
        entry(group, WireProblem.Case("Invalid"), WireProblem.Text("a part of the request has a value out of bounds"))

  private def access(problem: Access.Problem): WireProblem =
    val group = WireProblem.Group("access")
    problem match
      case Access.Problem.RefusedNetwork =>
        entry(group, WireProblem.Case("RefusedNetwork"), WireProblem.Text("requests from this network are refused"))
      case Access.Problem.UnknownHost =>
        entry(group, WireProblem.Case("UnknownHost"), WireProblem.Text("the Host header names no host of this server"))
      case Access.Problem.ForeignOrigin =>
        entry(
          group,
          WireProblem.Case("ForeignOrigin"),
          WireProblem.Text("a change from another site's page is refused")
        )
      case Access.Problem.KeyRequired =>
        entry(group, WireProblem.Case("KeyRequired"), WireProblem.Text("requests from this network need the API key"))
      case Access.Problem.WrongKey =>
        entry(group, WireProblem.Case("WrongKey"), WireProblem.Text("the API key is not this server's"))

  private def setting(problem: Setting.Problem): WireProblem =
    val group = WireProblem.Group("settings")
    problem match
      case Setting.Problem.Unreadable(_) =>
        entry(group, WireProblem.Case("Unreadable"), WireProblem.Text("the settings file cannot be read"))
      case Setting.Problem.Mistyped(_, _) =>
        entry(
          group,
          WireProblem.Case("Mistyped"),
          WireProblem.Text("an environment variable is not of its setting's kind")
        )
      case Setting.Problem.Malformed(_) =>
        entry(group, WireProblem.Case("Malformed"), WireProblem.Text("a setting's value does not parse"))
