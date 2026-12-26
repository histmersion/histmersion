package com.histmersion
package web.automation

import api.automation.autopilot.{AutopilotInfo, AutopilotOperations}
import api.automation.goals.{Goal, GoalOperations}
import api.automation.managers.{ManagerInfo, ManagerOperations}
import api.automation.models.{ModelOperations, QuotaInfo}
import api.automation.scheduler.{SchedulerInfo, SchedulerOperations}
import api.kernel.operation.Permission
import api.kernel.style.{Class, Token}
import api.settings.instance.UiConfig
import kernel.boundary.dom.DomValue
import kernel.boundary.dom.DomValue.writeProperty
import web.activity.Activity
import web.explore.results.Sidebar
import web.kernel.entitlement.{Allowed, Entitlements}
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Loaded, Request}
import web.kernel.route.Router
import web.research.Research
import web.shell.{ResearchSection, Route}

import com.raquo.laminar.api.L.*

final class OverviewView(
    router: Router[Route],
    transport: Fetcher,
    settings: UiConfig,
    decisions: DecisionsView,
    managers: ManagersView
):
  def element(held: Entitlements): HtmlElement =
    held.allowed[Permission.ResearchRead].fold(Sidebar.refused) { allowed =>
      given Allowed[Permission.ResearchRead] = allowed
      val scheduler = Request.of(SchedulerOperations, SchedulerOperations.ShowScheduler, transport)
      val autopilot = Request.of(AutopilotOperations, AutopilotOperations.ShowAutopilot, transport)
      val goals = Request.of(GoalOperations, GoalOperations.ListGoals, transport)
      val listed = Request.of(ManagerOperations, ManagerOperations.ListManagers, transport)
      val known = Var(Vector.empty[ManagerInfo])
      div(
        Classes.of(Class.ResearchOverview),
        listed.state.map(_.shown.map(_.managers)) --> (found => found.foreach(known.set)),
        div(
          Classes.of(Class.Card, Class.ResearchStateLine),
          span(child.text <-- scheduler.state.map(Sidebar.line[SchedulerInfo](SchedulerView.headline))),
          a(
            Classes.of(Class.CardLink),
            Route.followed(Route.Research(ResearchSection.State), router.go),
            "See the research state"
          )
        ),
        agents(autopilot, scheduler.state, held),
        div(
          Classes.of(Class.ResearchColumns),
          sectionTag(
            Classes.of(Class.Card),
            aria.label := "Needs your decision",
            div(
              Classes.of(Class.CardHead),
              h2("Needs your decision"),
              a(
                Classes.of(Class.CardLink),
                Route.followed(Route.Research(ResearchSection.Decisions), router.go),
                "All decisions"
              )
            ),
            decisions.oldest(held, shown = 3)
          ),
          sectionTag(
            Classes.of(Class.Card),
            aria.label := "Goals",
            div(
              Classes.of(Class.CardHead),
              h2("Goals"),
              a(
                Classes.of(Class.CardLink),
                Route.followed(Route.Research(ResearchSection.Goals), router.go),
                "All goals"
              )
            ),
            p(
              Classes.bound(goals.state.map(Sidebar.statusClasses)),
              child.text <-- goals.state.map(Sidebar.line[Goal.List](_ => ""))
            ),
            child <-- goals.state
              .map(_.shown.map(list => OverviewView.leading(list.goals)))
              .distinct
              .map(
                _.fold(emptyNode)(found => goalRows(found, known.signal.distinct))
              )
          )
        ),
        sectionTag(
          Classes.of(Class.Card),
          aria.label := "Activity",
          div(
            Classes.of(Class.CardHead),
            h2("Activity"),
            a(
              Classes.of(Class.CardLink),
              Route.followed(Route.Activity(Activity.Tab.Agents), router.go),
              "Full history"
            )
          ),
          div(
            Classes.of(Class.CardRow),
            a(Route.followed(Route.Activity(Activity.Tab.Running), router.go), "Running now")
          )
        ),
        sectionTag(
          Classes.of(Class.Card),
          aria.label := "Agent managers",
          div(Classes.of(Class.CardHead), h2("Agent managers, in detail")),
          div(Classes.of(Class.CardRow), managers.element(held))
        ),
        onMountCallback { _ =>
          scheduler.run(Some(SchedulerInfo.Count(0)))
          autopilot.run(())
          goals.run((None, Some(Goal.Count.lift.rewrapped(settings.pageSize)), None))
          listed.run(())
        }
      )
    }

  private def agents(
      autopilot: Request[Unit, AutopilotInfo],
      scheduler: Signal[Loaded[SchedulerInfo]],
      held: Entitlements
  ): HtmlElement =
    val mode = autopilot.state.map(_.shown.map(_.mode)).distinct
    sectionTag(
      Classes.of(Class.Card, Class.ResearchAgents),
      aria.label := "Agents",
      div(
        Classes.of(Class.ResearchAgentsText),
        div(
          Classes.of(Class.ResearchAgentsHead),
          child.text <-- mode.map(_.fold("Research agents")(OverviewView.heading))
        ),
        div(
          Classes.of(Class.Muted),
          child.text <-- scheduler.map(_.shown.fold("")(OverviewView.busyLine))
        ),
        held.allowed[Permission.SettingsRead].fold(emptyNode)(reading => weekly(reading))
      ),
      held
        .allowed[Permission.ResearchWrite]
        .fold(
          div(Classes.of(Class.Muted), child.text <-- mode.map(_.fold("")(OverviewView.modeLabel)))
        )(writing => modes(mode, writing, autopilot)),
      p(
        Classes.bound(autopilot.state.map(Sidebar.statusClasses)),
        child.text <-- autopilot.state.map(Sidebar.line[AutopilotInfo](_ => ""))
      )
    )

  private def weekly(allowed: Allowed[Permission.SettingsRead]): HtmlElement =
    given Allowed[Permission.SettingsRead] = allowed
    val quota = Request.of(ModelOperations, ModelOperations.Quota, transport)
    div(
      Classes.of(Class.Muted),
      child.text <-- quota.state.map(_.shown.fold("")(OverviewView.weekly)),
      onMountCallback(_ => quota.run(()))
    )

  private def modes(
      mode: Signal[Option[AutopilotInfo.Mode]],
      allowed: Allowed[Permission.ResearchWrite],
      autopilot: Request[Unit, AutopilotInfo]
  ): HtmlElement =
    given Allowed[Permission.ResearchWrite] = allowed
    val choose = Request.of(AutopilotOperations, AutopilotOperations.SetMode, transport)
    div(
      div(
        Classes.of(Class.Seg),
        role := "radiogroup",
        aria.label := "Agent state",
        OverviewView.modes.map { choice =>
          button(
            typ := "button",
            role := "radio",
            Classes.of(Class.SegOption),
            Classes.when(mode.map(_.contains(choice)), Class.IsOn),
            aria.checked <-- mode.map(_.contains(choice).toString),
            disabled <-- choose.state.map(DecisionsView.busy),
            OverviewView.modeLabel(choice),
            onClick --> (_ => choose.run(AutopilotInfo.Choice(mode = choice, by = None)))
          )
        }
      ),
      Research.after(choose, (_: AutopilotInfo) => autopilot.run(())),
      child <-- choose.state
        .map(RunControls.refused)
        .distinct
        .map(_.fold(emptyNode)(reason => p(Classes.of(Class.Status, Class.StatusFailed), role := "alert", reason)))
    )

  private def goalRows(found: Vector[Goal], known: Signal[Vector[ManagerInfo]]): HtmlElement =
    if found.isEmpty then p(Classes.of(Class.CardRow, Class.Muted), "No research goals yet.")
    else
      div(found.map { goal =>
        val progress = known.map(managers => ManagersView.goalProgress(goal.slug, managers)).distinct
        div(
          Classes.of(Class.CardRow, Class.GoalProgress),
          div(
            Classes.of(Class.GoalProgressHead),
            Research.badge(goal.status),
            a(Route.followed(Route.GoalPage(goal.slug), router.go), Research.written(goal.title)),
            span(Classes.of(Class.Muted), child.text <-- progress.map(_.words))
          ),
          div(
            Classes.of(Class.Meter),
            role := "progressbar",
            aria.label <-- progress.map(found =>
              s"${Research.written(goal.title)}: ${OverviewView.written(found.share)}% of its steps done"
            ),
            inContext(meter =>
              progress --> (found => meter.ref.writeProperty(s"--${Token.MeterFill.name}", found.share))
            ),
            i()
          )
        )
      })

object OverviewView:
  def written[A](value: A)(using dom: DomValue[A]): String = dom.write(value)

  def modes: Vector[AutopilotInfo.Mode] =
    Vector(AutopilotInfo.Mode("working"), AutopilotInfo.Mode("finish"), AutopilotInfo.Mode("pause"))

  def modeLabel(mode: AutopilotInfo.Mode): String = written(mode) match
    case "working" => "Working"
    case "finish"  => "Finish what is started"
    case "pause"   => "Paused"
    case other     => other

  def heading(mode: AutopilotInfo.Mode): String = written(mode) match
    case "working" => "The agents are working"
    case "finish"  => "The agents finish what they started"
    case "pause"   => "The agents are paused"
    case other     => s"Research agents: $other"

  def busyLine(info: SchedulerInfo): String =
    s"${written(info.occupied)} running now · ${written(info.waitingTotal)} waiting their turn"

  def weekly(info: QuotaInfo): String =
    info.plans
      .flatMap(pool =>
        pool.windows
          .find(window => written(window.kind).startsWith("seven_day") || written(window.limit).startsWith("seven_day"))
          .map(window => s"${written(pool.title)}: ${written(window.leftPct)}% of this week's limit left")
      )
      .mkString(" · ")

  def leading(goals: Vector[Goal]): Vector[Goal] =
    goals.filter(_.parentSlug.isEmpty).sortBy(goal => written(goal.updatedAt)).reverse.take(6)
