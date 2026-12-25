package com.histmersion
package web.automation

import api.automation.agents.{RunInfo, RunOperations}
import api.automation.managers.ManagerInfo
import api.kernel.operation.Permission
import api.kernel.style.Class
import web.activity.Activity
import web.explore.results.Sidebar
import web.kernel.entitlement.{Allowed, Entitlements}
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Request}
import web.kernel.route.Router
import web.shell.Route

import com.raquo.laminar.api.L.*

final class RunPage(router: Router[Route], transport: Fetcher, ticks: EventStream[Unit]):
  def element(id: RunInfo.Id, held: Entitlements): HtmlElement =
    held.allowed[Permission.ResearchRead].fold(Sidebar.refused) { allowed =>
      given Allowed[Permission.ResearchRead] = allowed
      val request = Request.of(RunOperations, RunOperations.Show, transport)
      val live = request.state.map(_.shown.forall(detail => RunsView.live(detail.run.status))).distinct
      div(
        Classes.of(Class.ItemPage),
        a(Route.followed(Route.Activity(Activity.Tab.Runs), router.go), "Every agent run"),
        p(
          Classes.bound(request.state.map(Sidebar.statusClasses)),
          role := "status",
          child.text <-- request.state.map(Sidebar.line[RunInfo.Detail](_ => ""))
        ),
        child <-- request.state.map(_.shown.map(_.run)).distinct.map(_.fold(emptyNode)(summary)),
        child <-- request.state
          .map(_.shown.map(_.run.status))
          .distinct
          .map(_.fold(emptyNode)(status => RunControls(transport, held).element(id, status, () => request.run(id)))),
        child <-- request.state.map(_.shown.map(_.steps)).distinct.map(_.fold(emptyNode)(steps)),
        child <-- live.map(polling => if polling then div(ticks --> (_ => request.run(id))) else emptyNode),
        onMountCallback(_ => request.run(id))
      )
    }

  private def summary(run: RunInfo): HtmlElement =
    div(
      h1(RunsView.headline(run)),
      span(Classes.of(Class.JobState, RunsView.stateClass(run.status)), RunsView.statusLabel(run.status)),
      dl(
        Classes.of(Class.Facts),
        dt("Run"),
        dd(RunsView.written(run.id)),
        dt("Pipeline"),
        dd(RunsView.written(run.pipeline)),
        dt("Target"),
        dd(RunsView.written(run.target)),
        dt("Started"),
        dd(run.creator.line(Some(RunsView.written(run.createdAt)))),
        dt("Updated"),
        dd(RunsView.written(run.updatedAt)),
        dt("Tokens"),
        dd(RunsView.tokens(run.usage)),
        dt("Cost"),
        dd(RunsView.written(run.costUsd), " USD"),
        run.context.model.toVector.flatMap(model => Vector(dt("Model"), dd(RunsView.written(model)))),
        run.context.goal.toVector.flatMap(goal =>
          Vector(
            dt("Goal"),
            dd(a(Route.followed(Route.GoalPage(RunsView.goalOf(goal)), router.go), RunsView.written(goal)))
          )
        ),
        run.context.manager.toVector.flatMap(manager =>
          Vector(
            dt("Manager"),
            dd(
              a(
                Route.followed(Route.ManagerPage(ManagerInfo.Id.lift.rewrapped(manager)), router.go),
                RunsView.written(manager)
              )
            )
          )
        ),
        run.context.parent.toVector.flatMap(parent =>
          Vector(
            dt("Started by run"),
            dd(a(Route.followed(Route.RunPage(parent), router.go), RunsView.written(parent)))
          )
        ),
        run.context.budgetUsd.toVector.flatMap(budget => Vector(dt("Budget"), dd(RunsView.written(budget), " USD")))
      ),
      run.observed.progress.map(progress => p(RunsView.written(progress))),
      run.observed.error.map(error => p(Classes.of(Class.Status, Class.StatusFailed), RunsView.written(error))),
      if run.observed.warnings.isEmpty then emptyNode
      else div(h2("Warnings"), ul(run.observed.warnings.map(warning => li(RunsView.written(warning))))),
      run.observed.result.map(result =>
        detailsTag(Classes.of(Class.RunTrace), summaryTag("Result"), pre(RunsView.written(result)))
      )
    )

  private def steps(found: Vector[RunInfo.Step]): HtmlElement =
    if found.isEmpty then p(Classes.of(Class.Muted), "No step has run yet.")
    else
      div(
        h2("Steps"),
        table(
          Classes.of(Class.DataTable),
          thead(tr(th("#"), th("Step"), th("State"), th("Attempt"), th("Model"), th("Tokens"), th("Cost"))),
          tbody(
            found.map(step =>
              tr(
                td(RunsView.written(step.seq)),
                td(RunsView.written(step.name)),
                td(
                  span(Classes.of(Class.JobState, RunsView.stateClass(step.status)), RunsView.statusLabel(step.status))
                ),
                td(RunsView.written(step.attempt)),
                td(step.actualModel.orElse(step.model).fold("")(RunsView.written(_))),
                td(RunsView.tokens(step.usage)),
                td(RunsView.written(step.costUsd))
              )
            )
          )
        ),
        found.map(step =>
          detailsTag(
            Classes.of(Class.RunTrace),
            summaryTag(s"${RunsView.written(step.seq)} · ${RunsView.written(step.name)}: ${step.trace.size} messages"),
            step.error.map(error => p(Classes.of(Class.Status, Class.StatusFailed), RunsView.written(error))),
            ol(
              step.trace.map(message =>
                li(
                  strong(RunsView.written(message.role)),
                  message.tool.map(tool => span(" · ", RunsView.written(tool))),
                  message.content.map(text => pre(RunsView.written(text))),
                  message.input.map(text => pre(RunsView.written(text))),
                  message.result.map(text => pre(RunsView.written(text)))
                )
              )
            )
          )
        )
      )
