package com.histmersion
package web.automation

import api.automation.agents.RunInfo
import api.automation.floor.FloorView
import api.automation.goals.Goal
import api.automation.managers.ManagerInfo
import api.automation.worklists.QueueItem
import api.kernel.style.Class
import api.settings.instance.{InstanceOperations, UiConfig}
import web.activity.Activity
import web.explore.{Delay, Explore}
import web.explore.results.Sidebar
import web.floor.FloorPanel
import web.kernel.entitlement.Entitlements
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Request}
import web.kernel.route.{HashState, Router}
import web.research.StateView
import web.shell.{ResearchSection, Route}
import web.windows.{UiState, WindowKey}

import com.raquo.laminar.api.L.*

import java.time.Clock

final class Automation(
    hash: HashState[UiState],
    router: Router[Route],
    open: WindowKey -> Unit,
    transport: Fetcher,
    clock: Clock,
    counters: UiConfig -> EventStream[Unit] = Activity.ticks,
    polls: UiConfig -> EventStream[Unit] = Automation.polls,
    listed: Option[(QueueItem.Job, Entitlements) -> HtmlElement] = None
):
  def overview(held: Entitlements): HtmlElement = configured { settings =>
    val decisions = DecisionsView(router, transport, settings)
    val managers = ManagersView(router, open, transport, counters(settings))
    val scheduler = SchedulerView(router, transport, settings, counters(settings))
    OverviewView(router, open, transport, decisions, managers, scheduler).element(held)
  }

  def decisions(held: Entitlements): HtmlElement = configured { settings =>
    sectionTag(
      Classes.of(Class.ResearchPane),
      h1(Classes.of(Class.PageTitle), "Needs your decision"),
      DecisionsView(router, transport, settings).element(held)
    )
  }

  def models(held: Entitlements): HtmlElement = ModelsView(transport, clock).element(held)

  def runs(scope: RunsView.Scope, held: Entitlements): HtmlElement = configured { settings =>
    RunsView(hash, router, open, transport, settings, polls(settings)).element(scope, held)
  }

  def run(id: RunInfo.Id, held: Entitlements): HtmlElement = configured { settings =>
    RunPage(router, transport, polls(settings), open, listed).element(id, held, pin = None)
  }

  def runPage(id: RunInfo.Id, held: Entitlements): HtmlElement = configured { settings =>
    RunPage(router, transport, polls(settings), open, listed).element(id, held, pin = Some(WindowKey.Run(id)))
  }

  def managers(held: Entitlements): HtmlElement = configured { settings =>
    ManagersView(router, open, transport, counters(settings)).element(held)
  }

  def manager(id: ManagerInfo.Id, held: Entitlements): HtmlElement = configured { settings =>
    ManagerPage(router, transport, settings, polls(settings), open).element(id, held, pin = None)
  }

  def managerPage(id: ManagerInfo.Id, held: Entitlements): HtmlElement = configured { settings =>
    ManagerPage(router, transport, settings, polls(settings), open).element(id, held, pin = Some(WindowKey.Manager(id)))
  }

  def floor(held: Entitlements): HtmlElement = configured { settings =>
    FloorPanel(Automation.opened(open, router), transport, settings).element(held)
  }

  def schedules(slug: Goal.Slug, held: Entitlements): HtmlElement = GoalSchedules(router, transport).element(slug, held)

  def pills(held: Entitlements): HtmlElement =
    configured(settings => TopPills(router.go, transport, counters(settings)).element(held))

  def page(route: Route, held: Entitlements): HtmlElement = route match
    case Route.Research(ResearchSection.Overview)  => overview(held)
    case Route.Research(ResearchSection.State)     => StateView(router, transport).element(held)
    case Route.Research(ResearchSection.Decisions) => decisions(held)
    case Route.Research(ResearchSection.Models)    => models(held)
    case Route.RunPage(id)                         => runPage(id, held)
    case Route.ManagerPage(id)                     => managerPage(id, held)
    case Route.Activity(tab)                       => Automation.scope(tab).fold(div())(scope => runs(scope, held))
    case Route.Explore | Route.Library(_) | Route.Research(_) | Route.GoalPage(_) | Route.PlacePage(_) |
        Route.EventPage(_) | Route.JobPage(_) | Route.Settings(_) | Route.Setup =>
      div()

  def window(key: WindowKey, held: Entitlements): HtmlElement = key match
    case WindowKey.Runs        => runs(RunsView.Scope.Every, held)
    case WindowKey.Run(id)     => run(id, held)
    case WindowKey.Models      => models(held)
    case WindowKey.Approvals   => decisions(held)
    case WindowKey.Managers    => managers(held)
    case WindowKey.Manager(id) => manager(id, held)
    case WindowKey.Floor       => floor(held)
    case WindowKey.Source(_) | WindowKey.Article(_) | WindowKey.Graph(_) | WindowKey.EditSource(_) | WindowKey.Jobs |
        WindowKey.Upload | WindowKey.UploadFor(_) | WindowKey.Acquire | WindowKey.Tasks | WindowKey.Log |
        WindowKey.ApiKey | WindowKey.About | WindowKey.Goals | WindowKey.GoalPage(_) | WindowKey.Merge =>
      div()

  private def configured(build: UiConfig => HtmlElement): HtmlElement =
    val config = Request.bootstrap(InstanceOperations, InstanceOperations.Config, transport)
    div(
      child <-- config.state.map(Explore.ready).distinct.map {
        case Some(settings) => build(settings)
        case None           =>
          p(
            Classes.bound(config.state.map(Sidebar.statusClasses)),
            child.text <-- config.state.map(Explore.settingsLine)
          )
      },
      onMountCallback(_ => config.run(()))
    )

object Automation:
  def opened(open: WindowKey => Unit, router: Router[Route])(opens: FloorView.Opens): Unit = opens match
    case FloorView.Opens.Runs      => open(WindowKey.Runs)
    case FloorView.Opens.Managers  => open(WindowKey.Managers)
    case FloorView.Opens.Approvals => open(WindowKey.Approvals)
    case FloorView.Opens.Acquire   => open(WindowKey.Acquire)
    case FloorView.Opens.Tasks     => open(WindowKey.Tasks)
    case FloorView.Opens.Scheduler => router.go(Route.Research(ResearchSection.Overview))

  def polls(settings: UiConfig): EventStream[Unit] =
    Delay.ticking(Delay.configured(settings.jobPollMs)).drop(1).mapTo(())

  def scope(tab: Activity.Tab): Option[RunsView.Scope] = tab match
    case Activity.Tab.Running => Some(RunsView.Scope.Running)
    case Activity.Tab.Agents  => Some(RunsView.Scope.Agents)
    case Activity.Tab.Yours   => Some(RunsView.Scope.Yours)
    case Activity.Tab.Runs    => Some(RunsView.Scope.Every)
    case Activity.Tab.Everything | Activity.Tab.Jobs | Activity.Tab.Problems | Activity.Tab.JobList |
        Activity.Tab.Worklog | Activity.Tab.Log =>
      None
