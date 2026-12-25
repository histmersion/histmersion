package com.histmersion
package web.automation

import api.automation.goals.Goal
import api.automation.managers.{ManagerInfo, ManagerOperations}
import api.kernel.operation.Permission
import api.kernel.style.Class
import kernel.boundary.dom.DomValue
import web.explore.results.Sidebar
import web.kernel.entitlement.{Allowed, Entitlements}
import web.kernel.markup.{Classes, Confirmation}
import web.kernel.request.{Fetcher, Request}
import web.kernel.route.Router
import web.research.Research
import web.shell.Route

import com.raquo.laminar.api.L.*

final class GoalSchedules(router: Router[Route], transport: Fetcher):
  def element(slug: Goal.Slug, held: Entitlements): HtmlElement =
    held.allowed[Permission.ResearchRead].fold(div()) { allowed =>
      given Allowed[Permission.ResearchRead] = allowed
      val request = Request.of(ManagerOperations, ManagerOperations.ListSchedules, transport)
      def load(): Unit = request.run(Some(slug))
      val writer = held.allowed[Permission.ResearchWrite]
      div(
        h3("Schedules"),
        p(
          Classes.bound(request.state.map(Sidebar.statusClasses)),
          child.text <-- request.state.map(Sidebar.line[ManagerInfo.Schedules](GoalSchedules.countLine))
        ),
        child <-- request.state.map(_.shown.map(_.schedules)).distinct.map {
          case None | Some(Vector()) => emptyNode
          case Some(found)           =>
            table(
              Classes.of(Class.DataTable),
              thead(tr(th("Sweep"), th("When (UTC)"), th("On"), th("Run cap"), th("Next"), th("Last run"), th(""))),
              tbody(
                found.map(schedule =>
                  tr(
                    td(GoalSchedules.written(schedule.sweep)),
                    td(schedule.cron.fold("")(GoalSchedules.written(_))),
                    td(if schedule.enabled == ManagerInfo.Flag(literal = true) then "on" else "off"),
                    td(schedule.budgetUsd.fold("")(usd => s"${GoalSchedules.written(usd)} USD")),
                    td(schedule.next.fold("")(GoalSchedules.written(_))),
                    td(
                      schedule.lastRun.fold[Modifier[HtmlElement]](emptyMod)(run =>
                        a(
                          Route.followed(Route.RunPage(run), router.go),
                          schedule.lastRunAt.fold("its run")(GoalSchedules.written(_))
                        )
                      )
                    ),
                    td(writer.fold(emptyNode)(write => remove(slug, schedule.sweep, write, () => load())))
                  )
                )
              )
            )
        },
        writer.fold(emptyNode)(write => form(slug, write, () => load())),
        onMountCallback(_ => load())
      )
    }

  private def remove(
      slug: Goal.Slug,
      sweep: ManagerInfo.Sweep,
      allowed: Allowed[Permission.ResearchWrite],
      changed: () => Unit
  ): HtmlElement =
    given Allowed[Permission.ResearchWrite] = allowed
    val request = Request.of(ManagerOperations, ManagerOperations.RemoveSchedule, transport)
    span(
      Confirmation(
        action = "Remove",
        question = "Remove this schedule?",
        act = () => request.run((slug, sweep))
      ).element,
      Research.after(request, (_: ManagerInfo.ScheduleRemoved) => changed()),
      child <-- request.state
        .map(RunControls.refused)
        .distinct
        .map(_.fold(emptyNode)(reason => span(Classes.of(Class.Status, Class.StatusFailed), reason)))
    )

  private def form(slug: Goal.Slug, allowed: Allowed[Permission.ResearchWrite], changed: () => Unit): HtmlElement =
    given Allowed[Permission.ResearchWrite] = allowed
    val request = Request.of(ManagerOperations, ManagerOperations.SetSchedule, transport)
    val sweep = Var(ManagerInfo.Sweep("acquisition"))
    val cron = Var(ManagerInfo.Cron(""))
    val budget = Var("")
    val enabled = Var(true)
    detailsTag(
      Classes.of(Class.ResearchForm),
      summaryTag("Schedule a sweep"),
      select(
        Classes.of(Class.Field),
        aria.label := "Sweep",
        GoalSchedules.sweeps.map(each => option(value := GoalSchedules.written(each), GoalSchedules.written(each))),
        controlled(
          value <-- sweep.signal.map(GoalSchedules.written(_)),
          onChange.mapToValue --> (text =>
            GoalSchedules.sweeps.find(GoalSchedules.written(_) == text).foreach(sweep.set)
          )
        )
      ),
      Research.field(cron, "Cron, in UTC"),
      input(
        Classes.of(Class.Field),
        aria.label := "Run cap in USD",
        placeholder := "Run cap in USD",
        controlled(value <-- budget.signal, onInput.mapToValue --> budget.writer)
      ),
      label(
        input(typ := "checkbox", controlled(checked <-- enabled.signal, onClick.mapToChecked --> enabled.writer)),
        " On"
      ),
      Research.button(
        "Save schedule",
        () =>
          request.run(
            (
              slug,
              sweep.now(),
              ManagerInfo.ScheduleSet(
                cron = cron.now(),
                enabled =
                  Some(if enabled.now() then ManagerInfo.Flag(literal = true) else ManagerInfo.Flag(literal = false)),
                budgetUsd = RunSelection.entry[ManagerInfo.Usd](budget.now().trim)
              )
            )
          )
      ),
      Research.status(request, (_: ManagerInfo.Schedule) => "Schedule saved."),
      Research.after(request, (_: ManagerInfo.Schedule) => changed())
    )

object GoalSchedules:
  def written[A](value: A)(using dom: DomValue[A]): String = dom.write(value)

  def sweeps: Vector[ManagerInfo.Sweep] = Vector(ManagerInfo.Sweep("acquisition"), ManagerInfo.Sweep("currency"))

  def countLine(found: ManagerInfo.Schedules): String =
    if found.schedules.isEmpty then "No sweep is scheduled for this goal." else ""
