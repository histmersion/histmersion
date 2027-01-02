package com.histmersion
package web.automation

import api.automation.activity.ActivityPage
import api.automation.autopilot.{AutopilotInfo, AutopilotOperations}
import api.automation.goals.Goal
import api.automation.managers.{ManagerInfo, ManagerOperations}
import api.automation.models.{ModelOperations, QuotaInfo}
import api.automation.scheduler.{SchedulerInfo, SchedulerOperations}
import api.kernel.operation.Permission
import api.kernel.style.{Class, Token}
import api.library.acquisition.AcquisitionOperations
import kernel.boundary.dom.DomValue
import kernel.boundary.dom.DomValue.writeProperty
import web.activity.{Activity, Feed}
import web.explore.results.Sidebar
import web.kernel.entitlement.{Allowed, Entitlements}
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Loaded, Request}
import web.kernel.route.Router
import web.research.{Research, StateView}
import web.shell.{ResearchSection, Route}
import web.windows.WindowKey

import com.raquo.laminar.api.L.*

final class OverviewView(
    router: Router[Route],
    open: WindowKey => Unit,
    transport: Fetcher,
    decisions: DecisionsView,
    managers: ManagersView,
    whoActsNext: SchedulerView
):
  def element(held: Entitlements): HtmlElement =
    held.allowed[Permission.ResearchRead].fold(Sidebar.refused) { allowed =>
      given Allowed[Permission.ResearchRead] = allowed
      val scheduler = Request.of(SchedulerOperations, SchedulerOperations.ShowScheduler, transport)
      val autopilot = Request.of(AutopilotOperations, AutopilotOperations.ShowAutopilot, transport)
      val listed = Request.of(ManagerOperations, ManagerOperations.ListManagers, transport)
      val known = Var(Vector.empty[ManagerInfo])
      div(
        Classes.of(Class.ResearchOverview),
        h1(Classes.of(Class.PageTitle), "Research"),
        listed.state.map(_.shown.map(_.managers)) --> (found => found.foreach(known.set)),
        div(
          Classes.of(Class.Card, Class.ResearchStateLine),
          held
            .allowed[Permission.LibraryRead]
            .fold(span(child.text <-- scheduler.state.map(Sidebar.line[SchedulerInfo](SchedulerView.headline))))(
              reading => totals(reading)
            ),
          a(
            Classes.of(Class.CardLink),
            Route.followed(Route.Research(ResearchSection.State), router.go),
            "See the research state"
          ),
          button(
            Classes.of(Class.Btn, Class.BtnSm, Class.BtnGhost),
            typ := "button",
            "Show the floor",
            onClick --> (_ => open(WindowKey.Floor))
          )
        ),
        agents(autopilot, scheduler.state, held),
        div(
          Classes.of(Class.ResearchColumns),
          decisions.card(held, shown = 3),
          sectionTag(
            Classes.of(Class.Card, Class.ResearchGoals),
            aria.label := "Goals",
            div(
              Classes.of(Class.CardHead),
              h2("Goals"),
              a(
                Classes.of(Class.CardLink),
                Route.followed(Route.Research(ResearchSection.Goals), router.go),
                child.text <-- autopilot.state.map(_.shown.fold("All goals")(info => s"All ${info.goals.size}"))
              )
            ),
            child <-- autopilot.state
              .map(_.shown.map(info => OverviewView.leading(info.goals)))
              .distinct
              .map {
                case None        => p(Classes.of(Class.CardRow, Class.Muted), "Loading…")
                case Some(found) => goalRows(found, known.signal.distinct)
              }
          )
        ),
        sectionTag(
          Classes.of(Class.Card, Class.ResearchActivity),
          aria.label := "Activity",
          div(
            Classes.of(Class.CardHead),
            h2("Activity"),
            div(
              Classes.of(Class.ActivityChips),
              OverviewView.chips
                .map(tab => a(Classes.of(Class.Fchip), Route.followed(Route.Activity(tab), router.go), tab.label))
            ),
            a(
              Classes.of(Class.CardLink),
              Route.followed(Route.Activity(Activity.Tab.Everything), router.go),
              "Full history"
            )
          ),
          Feed(
            router,
            transport,
            allowed,
            Some((id, status, changed) => RunControls(transport, held).element(id, status, changed))
          ).recent(None, ActivityPage.Limit(6))
        ),
        detailsTag(
          Classes.of(Class.ResearchManagers),
          aria.label := "Agent managers",
          onMountCallback(ctx => ctx.thisNode.ref.setAttribute("open", "")),
          summaryTag(Classes.of(Class.ResearchManagersHead), "Agent managers, in detail"),
          managers.element(held),
          whoActsNext.element(held)
        ),
        onMountCallback { _ =>
          scheduler.run(Some(SchedulerInfo.Count(0)))
          autopilot.run(())
          listed.run(())
        }
      )
    }

  private def totals(allowed: Allowed[Permission.LibraryRead]): HtmlElement =
    given Allowed[Permission.LibraryRead] = allowed
    val state = Request.of(AcquisitionOperations, AcquisitionOperations.State, transport)
    span(
      child.text <-- state.state.map(_.shown.fold("Who acts next…")(StateView.totals)),
      onMountCallback(_ => state.run((None, None, None)))
    )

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
        div(
          Classes.of(Class.Muted),
          child.text <-- autopilot.state.map(_.shown.fold("")(found => OverviewView.ingestsLine(found.ingests)))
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
            Classes.of(OverviewView.modeClass(choice).toSeq*),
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

  private def goalRows(found: Vector[AutopilotInfo.GoalProgress], known: Signal[Vector[ManagerInfo]]): HtmlElement =
    if found.isEmpty then p(Classes.of(Class.CardRow, Class.Muted), "No research goals yet.")
    else
      div(found.map { goal =>
        val slug = Goal.Slug.lift.rewrapped(goal.slug)
        val progress = known.map(managers => ManagersView.goalProgress(slug, managers)).distinct
        div(
          Classes.of(Class.CardRow, Class.GoalProgress),
          div(
            Classes.of(Class.GoalProgressHead),
            Research.badge(Goal.Status.lift.rewrapped(goal.stage)),
            a(
              Classes.of(Class.GoalProgressTitle),
              Route.followed(Route.GoalPage(slug), router.go),
              Research.written(goal.title)
            ),
            span(Classes.of(Class.Muted, Class.GoalProgressSteps), child.text <-- progress.map(_.words))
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
          ),
          OverviewView
            .blocker(goal)
            .fold(emptyNode)(reason => div(Classes.of(Class.Muted, Class.GoalBlocker), s"Blocked: $reason"))
        )
      })

object OverviewView:
  def chips: Vector[Activity.Tab] =
    Vector(
      Activity.Tab.Everything,
      Activity.Tab.Running,
      Activity.Tab.Agents,
      Activity.Tab.Jobs,
      Activity.Tab.Yours,
      Activity.Tab.Problems
    )

  def blocker(goal: AutopilotInfo.GoalProgress): Option[String] =
    written(goal.openApprovals).toIntOption.filter(_ > 0).map {
      case 1     => "waits for your decision"
      case count => s"waits for $count of your decisions"
    }

  def written[A](value: A)(using dom: DomValue[A]): String = dom.write(value)

  def modes: Vector[AutopilotInfo.Mode] =
    Vector(AutopilotInfo.Mode("working"), AutopilotInfo.Mode("finish"), AutopilotInfo.Mode("pause"))

  def modeClass(mode: AutopilotInfo.Mode): Option[Class] = written(mode) match
    case "pause"  => Some(Class.SegPaused)
    case "finish" => Some(Class.SegFinishing)
    case _        => None

  def modeLabel(mode: AutopilotInfo.Mode): String = written(mode) match
    case "working" => "Working"
    case "finish"  => "Finish current work, then pause"
    case "pause"   => "Pause now"
    case other     => other

  def heading(mode: AutopilotInfo.Mode): String = written(mode) match
    case "working" => "Research agents are working"
    case "finish"  => "Research agents are finishing current work, then pausing"
    case "pause"   => "Research agents are paused"
    case other     => s"Research agents: $other"

  def ingestsLine(ingests: AutopilotInfo.Ingests): String =
    s"ingests today ${written(ingests.today)}" +
      (if written(ingests.cap) == "0" then "" else s" of ${written(ingests.cap)}") +
      (if written(ingests.backlog) == "0" then "" else s" · ${written(ingests.backlog)} waiting to be ingested")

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

  def leading(goals: Vector[AutopilotInfo.GoalProgress]): Vector[AutopilotInfo.GoalProgress] =
    goals.filter(_.parent.isEmpty).sortBy(goal => goal.lastActivity.fold("")(written(_))).reverse.take(6)
