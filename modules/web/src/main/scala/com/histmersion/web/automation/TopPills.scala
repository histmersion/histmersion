package com.histmersion
package web.automation

import api.automation.agents.{RunInfo, RunOperations}
import api.automation.approvals.{Approval, ApprovalOperations}
import api.automation.autopilot.{AutopilotInfo, AutopilotOperations}
import api.kernel.operation.Permission
import api.kernel.style.Class
import kernel.boundary.dom.DomValue
import web.activity.Activity
import web.kernel.entitlement.{Allowed, Entitlements}
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Request}
import web.kernel.route.Router
import web.shell.{ResearchSection, Route}

import com.raquo.laminar.api.L.*

final class TopPills(router: Router[Route], transport: Fetcher, ticks: EventStream[Unit]):
  def element(held: Entitlements): HtmlElement =
    held.allowed[Permission.ResearchRead].fold(span()) { allowed =>
      given Allowed[Permission.ResearchRead] = allowed
      val autopilot = Request.of(AutopilotOperations, AutopilotOperations.ShowAutopilot, transport)
      val runs = Request.of(RunOperations, RunOperations.ListRuns, transport)
      val digest = Request.of(ApprovalOperations, ApprovalOperations.Digest, transport)
      def load(): Unit =
        autopilot.run(())
        runs.run(TopPills.moving)
        digest.run(())
      val agents = autopilot.state
        .map(_.shown.map(_.mode))
        .combineWith(runs.state.map(_.shown.map(_.page.total)))
        .distinct
      val open = digest.state.map(_.shown.map(_.total)).distinct
      span(
        Classes.of(Class.BtnGroup),
        button(
          typ := "button",
          Classes.of(Class.Pill),
          aria.label <-- agents.map(TopPills.agentsLine.tupled),
          title <-- agents.map(TopPills.agentsLine.tupled),
          span(Classes.of(Class.PillDot), Classes.when(agents.map((_, moving) => TopPills.busy(moving)), Class.IsOn)),
          span(Classes.of(Class.PillText), child.text <-- agents.map(TopPills.agentsLine.tupled)),
          onClick --> (_ => router.go(Route.Activity(Activity.Tab.Running)))
        ),
        button(
          typ := "button",
          Classes.of(Class.Pill),
          Classes.when(open.map(TopPills.waiting), Class.PillAttn),
          aria.label <-- open.map(TopPills.decisionsLine),
          title <-- open.map(TopPills.decisionsLine),
          span(Classes.of(Class.PillText), child.text <-- open.map(TopPills.decisionsLine)),
          onClick --> (_ => router.go(Route.Research(ResearchSection.Decisions)))
        ),
        ticks --> (_ => load()),
        onMountCallback(_ => load())
      )
    }

object TopPills:
  private def written[A](value: A)(using dom: DomValue[A]): String = dom.write(value)

  def moving: RunInfo.ListQuery =
    RunInfo.ListQuery(
      status = Some(Vector(RunInfo.Status("queued"), RunInfo.Status("running"))),
      pipeline = None,
      manager = None,
      goal = None,
      model = None,
      provider = None,
      origin = None,
      since = None,
      until = None,
      subject = None,
      limit = Some(RunInfo.Count(1)),
      before = None,
      upTo = None
    )

  def busy(moving: Option[RunInfo.Count]): Boolean = moving.exists(_ != RunInfo.Count(0))

  def agentsLine(mode: Option[AutopilotInfo.Mode], moving: Option[RunInfo.Count]): String =
    val state = mode.fold("Agents")(found =>
      written(found) match
        case "pause"  => "Agents paused"
        case "finish" => "Agents finishing"
        case _        => "Agents working"
    )
    moving.fold(state)(count => s"$state · ${written(count)} running")

  def waiting(total: Option[Approval.Count]): Boolean = total.exists(_ != Approval.Count(0))

  def decisionsLine(total: Option[Approval.Count]): String = total match
    case Some(count) if count != Approval.Count(0) => s"${written(count)} decisions wait"
    case Some(_)                                   => "No decisions wait"
    case None                                      => "Decisions"
