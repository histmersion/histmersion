package com.histmersion
package web.automation

import api.automation.goals.Goal
import api.automation.managers.{ManagerInfo, ManagerOperations}
import api.kernel.operation.Permission
import api.kernel.style.Class
import kernel.Newtype
import kernel.boundary.dom.DomValue
import web.explore.results.Sidebar
import web.kernel.entitlement.{Allowed, Entitlements}
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Request}
import web.kernel.route.Router
import web.shell.Route
import web.windows.WindowKey

import com.raquo.laminar.api.L.*
import io.github.iltotore.iron.constraint.any.Pure

final class ManagersView(router: Router[Route], open: WindowKey -> Unit, transport: Fetcher, ticks: EventStream[Unit]):
  def element(held: Entitlements): HtmlElement =
    held.allowed[Permission.ResearchRead].fold(Sidebar.refused) { allowed =>
      given Allowed[Permission.ResearchRead] = allowed
      val request = Request.of(ManagerOperations, ManagerOperations.ListManagers, transport)
      div(
        Classes.of(Class.ActivityPane),
        p(
          Classes.bound(request.state.map(Sidebar.statusClasses)),
          role := "status",
          child.text <-- request.state.map(Sidebar.line[ManagerInfo.List](ManagersView.countLine))
        ),
        ul(
          Classes.of(Class.ActivityList),
          children <-- request.state
            .map(_.shown.fold(Vector.empty[ManagerInfo])(_.managers))
            .split(_.id)((id, _, updates) => row(id, updates, held, () => request.run(())))
        ),
        ticks --> (_ => request.run(())),
        onMountCallback(_ => request.run(()))
      )
    }

  private def row(
      id: ManagerInfo.Id,
      updates: Signal[ManagerInfo],
      held: Entitlements,
      changed: () => Unit
  ): HtmlElement =
    li(
      Classes.of(Class.ActivityRow),
      span(
        Classes.of(Class.JobState),
        Classes.bound(updates.map(manager => Seq(ManagersView.stateClass(manager.state)))),
        child.text <-- updates.map(ManagersView.badge)
      ),
      div(
        p(
          a(Route.followed(Route.ManagerPage(id), router.go), ManagersView.written(id)),
          child <-- updates.map(_.goal).distinct.map {
            case Some(goal) =>
              span(" for goal ", a(Route.followed(Route.GoalPage(goal), router.go), ManagersView.written(goal)))
            case None => emptyNode
          }
        ),
        p(Classes.of(Class.Muted), child.text <-- updates.map(ManagersView.factsLine)),
        div(
          Classes.of(Class.Toolbar),
          button(typ := "button", Classes.of(Class.Btn), "Open window", onClick --> (_ => open(WindowKey.Manager(id)))),
          child <-- updates
            .map(_.state)
            .distinct
            .map(state => ManagerControls(transport, held).element(id, state, changed))
        )
      )
    )

object ManagersView:
  enum Action(val label: String) derives CanEqual:
    case Pause extends Action("Pause")
    case Resume extends Action("Resume")
    case Stop extends Action("Stop")

  type Steps = Steps.T
  object Steps extends Newtype[Int, Pure]:
    def of(count: ManagerInfo.Count): Steps = lift.carried[ManagerInfo.Count, Pure](count)
    def sum(parts: Vector[Steps]): Steps = carry(parts.map(unwrap).sum)
    def percent(done: Steps, total: Steps): Steps =
      if unwrap(total) <= 0 then carry(0) else carry((unwrap(done) * 100 / unwrap(total)).max(0).min(100))
    def words(done: Steps, total: Steps): String =
      if unwrap(total) <= 0 then "no steps yet" else s"${unwrap(done)} of ${unwrap(total)} steps"

  def written[A](value: A)(using dom: DomValue[A]): String = dom.write(value)

  private def active: ManagerInfo.State = ManagerInfo.State("active")
  private def paused: ManagerInfo.State = ManagerInfo.State("paused")
  private def stopped: ManagerInfo.State = ManagerInfo.State("stopped")

  def actions(state: ManagerInfo.State): Vector[Action] =
    if state == active then Vector(Action.Pause, Action.Stop)
    else if state == paused then Vector(Action.Resume, Action.Stop)
    else if state == stopped then Vector(Action.Resume)
    else Vector.empty

  def stateClass(state: ManagerInfo.State): Class =
    if state == active then Class.StateInReview
    else if state == paused then Class.StateStopped
    else Class.StateQueued

  def badge(manager: ManagerInfo): String =
    if manager.state == active then manager.status.fold("Active")(written(_))
    else if manager.state == paused then "Paused"
    else if manager.state == stopped then "Stopped"
    else written(manager.state)

  def countLine(listed: ManagerInfo.List): String =
    if listed.managers.isEmpty then "No agent managers yet." else ""

  def tally(counts: ManagerInfo.Counts, status: ManagerInfo.Status): Option[ManagerInfo.Count] =
    counts.byStatus.find(_.status == status).map(_.count)

  def factsLine(manager: ManagerInfo): String =
    Vector(
      Some(written(manager.kind)),
      Some(
        manager.counts.byStatus
          .map(found => s"${written(found.count)} ${written(found.status)}")
          .mkString(", ")
      ).filter(_.nonEmpty),
      Some(s"${written(manager.counts.inFlight)} runs in flight"),
      Some(written(manager.today)),
      manager.backlogLine.map(written),
      manager.cron.map(cron => s"cron ${written(cron)}"),
      manager.nextTick.map(at => s"next ${written(at)}"),
      manager.lastEvent.map(event => s"last: ${written(event.text)}")
    ).flatten.mkString(" · ")

  final case class Progress(share: Steps, words: String) derives CanEqual

  def goalProgress(goal: Goal.Slug, managers: Vector[ManagerInfo]): Progress =
    val mine = managers.filter(_.goal.contains(goal))
    val done = Steps.sum(mine.flatMap(manager => tally(manager.counts, ManagerInfo.Status("done"))).map(Steps.of))
    val total = Steps.sum(mine.map(manager => Steps.of(manager.counts.total)))
    Progress(share = Steps.percent(done = done, total = total), words = Steps.words(done = done, total = total))
