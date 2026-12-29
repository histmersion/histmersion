package com.histmersion
package web.automation

import api.automation.managers.{ManagerInfo, ManagerOperations}
import api.kernel.operation.Permission
import api.kernel.style.Class
import web.activity.Activity
import web.kernel.entitlement.{Allowed, Entitlements}
import web.kernel.markup.{Classes, Confirmation}
import web.kernel.request.{Fetcher, Loaded, Request}

import com.raquo.laminar.api.L.*

final class ManagerControls(transport: Fetcher, held: Entitlements):
  def element(id: ManagerInfo.Id, state: ManagerInfo.State, changed: () => Unit): HtmlElement =
    held.allowed[Permission.ResearchWrite].fold(span()) { allowed =>
      given Allowed[Permission.ResearchWrite] = allowed
      val pause = Request.of(ManagerOperations, ManagerOperations.PauseManager, transport)
      val resume = Request.of(ManagerOperations, ManagerOperations.ResumeManager, transport)
      val stop = Request.of(ManagerOperations, ManagerOperations.StopManager, transport)
      val busy = pause.state
        .combineWith(resume.state, stop.state)
        .map((pausing, resuming, stopping) =>
          Activity.loading(pausing) || Activity.loading(resuming) || Activity.loading(stopping)
        )
      span(
        Classes.of(Class.BtnGroup),
        ManagersView.actions(state).flatMap {
          case ManagersView.Action.Stop =>
            Vector(
              Confirmation(
                action = "Stop",
                question = "Stop this manager: cancel its runs in flight and its open items?",
                act = () => stop.run(id)
              ).element
            )
          case ManagersView.Action.Pause =>
            Vector(
              button(
                typ := "button",
                Classes.of(Class.Btn),
                title := "Start no new runs; its runs in flight go on",
                ManagersView.Action.Pause.label,
                disabled <-- busy,
                onClick --> (_ => pause.run((id, None)))
              ),
              button(
                typ := "button",
                Classes.of(Class.Btn),
                title := "Also pause its runs in flight",
                "Pause + runs",
                disabled <-- busy,
                onClick --> (_ => pause.run((id, Some(ManagerInfo.Flag(literal = true)))))
              )
            )
          case ManagersView.Action.Resume =>
            Vector(
              button(
                typ := "button",
                Classes.of(Class.Btn, Class.BtnPrimary),
                ManagersView.Action.Resume.label,
                disabled <-- busy,
                onClick --> (_ => resume.run(id))
              )
            )
        },
        Vector(pause.state, resume.state, stop.state).map(state =>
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
