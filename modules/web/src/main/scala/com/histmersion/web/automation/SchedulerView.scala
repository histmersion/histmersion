package com.histmersion
package web.automation

import api.automation.managers.ManagerInfo
import api.automation.scheduler.{ScheduleInfo, SchedulerInfo, SchedulerOperations}
import api.kernel.operation.Permission
import api.kernel.style.Class
import api.settings.instance.UiConfig
import kernel.boundary.dom.DomValue
import web.explore.results.Sidebar
import web.kernel.entitlement.{Allowed, Entitlements}
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Request}
import web.kernel.route.Router
import web.research.Research
import web.shell.Route

import com.raquo.laminar.api.L.*

import scala.math.Ordering.Implicits.infixOrderingOps

final class SchedulerView(router: Router[Route], transport: Fetcher, settings: UiConfig, ticks: EventStream[Unit]):
  def element(held: Entitlements): HtmlElement =
    held.allowed[Permission.ResearchRead].fold(Sidebar.refused) { allowed =>
      given Allowed[Permission.ResearchRead] = allowed
      val scheduler = Request.of(SchedulerOperations, SchedulerOperations.ShowScheduler, transport)
      val focus = Request.of(SchedulerOperations, SchedulerOperations.ShowFocus, transport)
      val stalls = Request.of(SchedulerOperations, SchedulerOperations.ShowStalls, transport)
      val schedule = Request.of(SchedulerOperations, SchedulerOperations.ShowSchedule, transport)
      def load(): Unit =
        scheduler.run(Some(SchedulerInfo.Count.lift.rewrapped(settings.pageSize)))
        focus.run(())
        stalls.run(None)
        schedule.run(())
      sectionTag(
        Classes.of(Class.ResearchPane),
        h2(Classes.of(Class.PanelTitle), "Who acts next"),
        div(Classes.of(Class.Toolbar), Research.button("Refresh", () => load())),
        p(
          Classes.bound(scheduler.state.map(Sidebar.statusClasses)),
          role := "status",
          child.text <-- scheduler.state.map(Sidebar.line[SchedulerInfo](SchedulerView.headline))
        ),
        child <-- scheduler.state.map(_.shown).distinct.map(_.fold(emptyNode)(status)),
        h3("What runs next"),
        p(
          Classes.bound(schedule.state.map(Sidebar.statusClasses)),
          child.text <-- schedule.state.map(Sidebar.line[ScheduleInfo](SchedulerView.scheduleLine))
        ),
        child <-- schedule.state.map(_.shown).distinct.map(_.fold(emptyNode)(upcoming)),
        h3("Goals in focus"),
        p(
          Classes.bound(focus.state.map(Sidebar.statusClasses)),
          child.text <-- focus.state.map(Sidebar.line[SchedulerInfo.Focus](SchedulerView.focusLine))
        ),
        held.allowed[Permission.ResearchWrite] match
          case Some(writing) => steering(focus, writing)
          case None          => child <-- focus.state.map(_.shown).distinct.map(_.fold(emptyNode)(focused(_, None)))
        ,
        h3("Stalled goals"),
        p(
          Classes.bound(stalls.state.map(Sidebar.statusClasses)),
          child.text <-- stalls.state.map(Sidebar.line[SchedulerInfo.Stalls](SchedulerView.stallsLine))
        ),
        child <-- stalls.state.map(_.shown).distinct.map(_.fold(emptyNode)(stalled)),
        ticks --> (_ => load()),
        onMountCallback(_ => load())
      )
    }

  private def status(info: SchedulerInfo): HtmlElement =
    div(
      info.changes.map(change => p(Classes.of(Class.Muted), SchedulerView.written(change))),
      p(Classes.of(Class.Muted), SchedulerView.strategyLine(info)),
      h3("Started"),
      lines(info.started, "Nothing was started on the last pass."),
      h3(s"Waiting (${SchedulerView.written(info.waitingTotal)})"),
      lines(info.waiting, "Nothing waits."),
      if info.types.isEmpty then emptyNode
      else
        table(
          Classes.of(Class.DataTable),
          thead(tr(th("Work"), th("Weight"), th("Priority"), th("Recent"), th("Waiting"))),
          tbody(
            info.types.map(job =>
              tr(
                td(SchedulerView.written(job.label)),
                td(SchedulerView.written(job.weight)),
                td(SchedulerView.written(job.priority)),
                td(SchedulerView.written(job.recent)),
                td(SchedulerView.written(job.waiting))
              )
            )
          )
        )
    )

  private def upcoming(schedule: ScheduleInfo): HtmlElement =
    if schedule.goals.isEmpty then p(Classes.of(Class.Muted), "Nothing is scheduled and nothing waits.")
    else
      table(
        Classes.of(Class.DataTable),
        thead(tr(th("Goal"), th("Next firing (UTC)"), th("Crons"), th("Started"), th("Waiting"), th("Held by"))),
        tbody(
          schedule.goals.map(row =>
            tr(
              td(
                row.goal.fold[Modifier[HtmlElement]]("without a goal")(goal =>
                  a(Route.followed(Route.GoalPage(goal), router.go), SchedulerView.written(goal))
                )
              ),
              td(SchedulerView.nextLine(row)),
              td(row.firings.map(firing => div(SchedulerView.firingLine(firing)))),
              td(SchedulerView.written(row.started)),
              td(row.waiting.size.toString),
              td(
                row.holds.map(hold =>
                  div(
                    span(Classes.of(Class.JobState), SchedulerView.written(hold.code)),
                    " ",
                    SchedulerView.written(hold.why)
                  )
                )
              )
            )
          )
        )
      )

  private def lines(found: Vector[SchedulerInfo.Line], none: String): HtmlElement =
    if found.isEmpty then p(Classes.of(Class.Muted), none)
    else
      ul(
        Classes.of(Class.ActivityList),
        found.map(line =>
          li(
            Classes.of(Class.ActivityRow),
            span(Classes.of(Class.JobState), line.position.fold("·")(at => s"#${SchedulerView.written(at)}")),
            div(
              p(
                s"${SchedulerView.written(line.job)} · ${SchedulerView.written(line.target)} · ",
                a(
                  Route.followed(Route.ManagerPage(ManagerInfo.Id.lift.rewrapped(line.manager)), router.go),
                  SchedulerView.written(line.manager)
                ),
                line.goal.map(goal =>
                  span(" for goal ", a(Route.followed(Route.GoalPage(goal), router.go), SchedulerView.written(goal)))
                )
              ),
              p(
                Classes.of(Class.Muted),
                s"${SchedulerView.written(line.why)} · waited ${SchedulerView.written(line.waitedMinutes)} min"
              )
            )
          )
        )
      )

  private def steering(
      focus: Request[Unit, SchedulerInfo.Focus],
      allowed: Allowed[Permission.ResearchWrite]
  ): HtmlElement =
    given Allowed[Permission.ResearchWrite] = allowed
    val set = Request.of(SchedulerOperations, SchedulerOperations.SetFocus, transport)
    val shown = Var(Option.empty[SchedulerInfo.Focus])
    val cap = Var("")
    div(
      focus.state.map(_.shown).changes --> (found => if found.isDefined then shown.set(found)),
      set.state.map(_.shown).changes --> (found => if found.isDefined then shown.set(found)),
      shown.signal.map(_.flatMap(_.max).fold("")(SchedulerView.written(_))).distinct --> cap.writer,
      div(
        Classes.of(Class.Toolbar),
        span(Classes.of(Class.Muted), child.text <-- shown.signal.map(_.fold("")(SchedulerView.focusHead))),
        span(
          Classes.of(Class.BtnGroup),
          input(
            typ := "number",
            Classes.of(Class.Field, Class.ManagerPrio),
            aria.label := "the cap of active goals",
            minAttr := "0",
            controlled(value <-- cap.signal, onInput.mapToValue --> cap.writer)
          ),
          button(
            typ := "button",
            Classes.of(Class.Btn, Class.BtnSm),
            "Set cap",
            title := "At most this many goals active for model work (0 = no cap)",
            onClick --> (_ => SchedulerView.capped(cap.now()).foreach(set.run))
          ),
          child <-- shown.signal
            .map(_.exists(SchedulerView.capSetByPerson))
            .distinct
            .map(byPerson =>
              if byPerson then
                button(
                  typ := "button",
                  Classes.of(Class.Btn, Class.BtnSm),
                  "Default",
                  title := "Back to agents.autopilot.max-active-goals",
                  onClick --> (_ => set.run(SchedulerView.uncapped))
                )
              else emptyNode
            )
        )
      ),
      child <-- set.state
        .map(RunControls.refused)
        .distinct
        .map(_.fold(emptyNode)(reason => p(Classes.of(Class.Status, Class.StatusFailed), reason))),
      child <-- shown.signal.distinct.map(_.fold(emptyNode)(focused(_, Some(set))))
    )

  private def focused(
      focus: SchedulerInfo.Focus,
      steer: Option[Request[SchedulerInfo.FocusSet, SchedulerInfo.Focus]]
  ): HtmlElement =
    ul(
      Classes.of(Class.ActivityList),
      (focus.active ++ focus.queued).map(goal =>
        li(
          Classes.of(Class.ActivityRow),
          span(Classes.of(Class.JobState), SchedulerView.written(goal.stage)),
          div(
            a(Route.followed(Route.GoalPage(goal.goal), router.go), SchedulerView.written(goal.goal)),
            p(Classes.of(Class.Muted), SchedulerView.focusedLine(goal)),
            steer.map { set =>
              val (label, tip) = SchedulerView.pinWording(goal)
              div(
                Classes.of(Class.Toolbar),
                button(
                  typ := "button",
                  Classes.of(Class.Btn, Class.BtnSm),
                  label,
                  title := tip,
                  onClick --> (_ => set.run(SchedulerView.pinning(goal)))
                )
              )
            }
          )
        )
      )
    )

  private def stalled(found: SchedulerInfo.Stalls): HtmlElement =
    ul(
      Classes.of(Class.ActivityList),
      found.stalls.map(stall =>
        li(
          Classes.of(Class.ActivityRow),
          span(Classes.of(Class.JobState, Class.StateStopped), s"${SchedulerView.written(stall.idleDays)} days"),
          div(
            a(Route.followed(Route.GoalPage(stall.goal), router.go), SchedulerView.written(stall.goal)),
            p(SchedulerView.written(stall.why)),
            p(Classes.of(Class.Muted), s"To unblock: ${SchedulerView.written(stall.unblock)}")
          )
        )
      )
    )

object SchedulerView:
  def written[A](value: A)(using dom: DomValue[A]): String = dom.write(value)

  def scheduleLine(schedule: ScheduleInfo): String =
    written(SchedulerInfo.passLine(schedule.mode, schedule.lastPass, schedule.lastPassSeconds))

  def nextLine(row: ScheduleInfo.Row): String =
    if row.due == SchedulerInfo.Flag(literal = true) then "due now"
    else row.next.fold(row.notDueUntil.fold("no cron ahead")(at => s"work due at ${written(at)}"))(written(_))

  def firingLine(firing: ScheduleInfo.Firing): String =
    s"${written(firing.manager)}: ${written(firing.cron)} · ${written(firing.state)}" +
      firing.next.fold("")(at => s" ${written(at)}")

  def headline(info: SchedulerInfo): String =
    written(SchedulerInfo.passLine(info.mode, info.lastPass, info.lastPassSeconds)) + " · " +
      s"${written(info.occupied)} of ${written(info.maxRuns)} places in use · ${written(info.waitingTotal)} waiting · " +
      s"strategy ${written(info.strategy)}" +
      (if info.pools.isEmpty then ""
       else
         " · " + info.pools
           .map(use => s"${written(use.pool)} ${written(use.used)}${use.cap.fold("")(cap => s"/${written(cap)}")}")
           .mkString(", ")) +
      (if written(info.forPerson) == "0" then "" else s" · ${written(info.forPerson)} wait for a person") +
      (if info.draining == SchedulerInfo.Flag(literal = true) then " · finishing: nothing new starts" else "")

  def strategyLine(info: SchedulerInfo): String =
    info.strategies
      .map(offered =>
        s"${written(offered.name)}${if offered.name == info.strategy then " (in effect)" else ""}: ${written(offered.describe)}"
      )
      .mkString(" · ")

  def focusLine(focus: SchedulerInfo.Focus): String =
    if focus.active.isEmpty && focus.queued.isEmpty then "No goal is in focus."
    else if focus.inForce == SchedulerInfo.Flag(literal = true) then ""
    else "The pins and priorities rank the goals."

  def pinned(goal: SchedulerInfo.Focused): Boolean = goal.pinned == SchedulerInfo.Flag(literal = true)

  def pinWording(goal: SchedulerInfo.Focused): (String, String) =
    if pinned(goal) then ("Unpin", "Let the focus choose again")
    else ("Pin", "Keep this goal active (it takes a slot now)")

  def pinning(goal: SchedulerInfo.Focused): SchedulerInfo.FocusSet =
    SchedulerInfo.FocusSet(
      action = if pinned(goal) then SchedulerInfo.Action("unpin") else SchedulerInfo.Action("pin"),
      goal = Some(goal.goal),
      value = None
    )

  def capped(text: String): Option[SchedulerInfo.FocusSet] =
    summon[DomValue[SchedulerInfo.Level]]
      .read(text.trim)
      .toOption
      .filter(_ >= SchedulerInfo.Level(0))
      .map(level => SchedulerInfo.FocusSet(action = SchedulerInfo.Action("max"), goal = None, value = Some(level)))

  def uncapped: SchedulerInfo.FocusSet =
    SchedulerInfo.FocusSet(action = SchedulerInfo.Action("max"), goal = None, value = None)

  def capSetByPerson(focus: SchedulerInfo.Focus): Boolean = focus.from == SchedulerInfo.Text("person")

  def focusHead(focus: SchedulerInfo.Focus): String =
    val cap = focus.max.filter(_ => focus.inForce == SchedulerInfo.Flag(literal = true)) match
      case Some(most) => s"Focus: at most ${written(most)} active goals"
      case None       => "Focus: not in force"
    cap + (if capSetByPerson(focus) then " (cap set by a person)" else "")

  def focusedLine(goal: SchedulerInfo.Focused): String =
    Vector(
      Some(written(goal.why)),
      Option.when(goal.pinned == SchedulerInfo.Flag(literal = true))("pinned"),
      Some(s"priority ${written(goal.priority)}")
    ).flatten.mkString(" · ")

  def stallsLine(found: SchedulerInfo.Stalls): String =
    if found.stalls.isEmpty then s"No goal stalled for ${written(found.days)} days."
    else
      s"${found.stalls.size} stalled: " +
        found.byReason.map(reason => s"${written(reason.code)} ${written(reason.count)}").mkString(" · ")
