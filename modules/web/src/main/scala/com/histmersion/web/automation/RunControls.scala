package com.histmersion
package web.automation

import api.automation.agents.{RunInfo, RunOperations}
import api.kernel.operation.Permission
import api.kernel.style.Class
import kernel.boundary.dom.DomValue
import web.activity.Activity
import web.explore.results.Sidebar
import web.kernel.entitlement.{Allowed, Entitlements}
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Loaded, Request}

import com.raquo.laminar.api.L.*

final class RunControls(transport: Fetcher, held: Entitlements):
  def element(
      id: RunInfo.Id,
      status: RunInfo.Status,
      changed: () => Unit,
      budget: Option[RunInfo.BudgetUsd] = None
  ): HtmlElement =
    held.allowed[Permission.ResearchWrite].fold(span()) { allowed =>
      given Allowed[Permission.ResearchWrite] = allowed
      val pause = Request.of(RunOperations, RunOperations.Pause, transport)
      val resume = Request.of(RunOperations, RunOperations.Resume, transport)
      val cancel = Request.of(RunOperations, RunOperations.Cancel, transport)
      val raise = Var("")
      val busy = pause.state
        .combineWith(resume.state, cancel.state)
        .map((pausing, resuming, cancelling) =>
          Activity.loading(pausing) || Activity.loading(resuming) || Activity.loading(cancelling)
        )
      def act(action: RunsView.Action): Unit = action match
        case RunsView.Action.Pause  => pause.run(id)
        case RunsView.Action.Resume => resume.run((id, RunControls.resumed(raise.now())))
        case RunsView.Action.Cancel => cancel.run(id)
      span(
        Classes.of(Class.BtnGroup),
        if RunsView.actions(status).contains(RunsView.Action.Resume) then
          input(
            typ := "text",
            Classes.of(Class.Field),
            aria.label := "new budget in USD",
            placeholder := RunControls.budgetHint(budget),
            controlled(value <-- raise.signal, onInput.mapToValue --> raise.writer)
          )
        else emptyNode,
        RunsView
          .actions(status)
          .map(action =>
            button(
              typ := "button",
              Classes.of(Class.Btn),
              action.label,
              disabled <-- busy,
              onClick --> (_ => act(action))
            )
          ),
        Vector(pause.state, resume.state, cancel.state).map(state =>
          Seq[Modifier[HtmlElement]](
            state.changes.collect { case Loaded.Ready(_) => () } --> (_ => changed()),
            child <-- state
              .map(RunControls.refused)
              .distinct
              .map(
                _.fold(emptyNode)(reason =>
                  span(Classes.of(Class.Status, Class.StatusFailed), role := "status", reason)
                )
              )
          )
        )
      )
    }

object RunControls:
  def resumed(typed: String): RunInfo.Resume =
    RunInfo.Resume(
      budgetUsd =
        Some(typed.trim).filter(_.nonEmpty).flatMap(text => summon[DomValue[RunInfo.BudgetUsd]].read(text).toOption),
      budgetTokens = None
    )

  def budgetHint(budget: Option[RunInfo.BudgetUsd]): String =
    budget.fold("budget USD")(found => s"budget USD (now ${summon[DomValue[RunInfo.BudgetUsd]].write(found)})")

  def refused[O](state: Loaded[O]): Option[String] = state match
    case Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => Some(Sidebar.line[O](_ => "")(state))
    case Loaded.Idle | Loaded.Loading(_) | Loaded.Ready(_)         => None
