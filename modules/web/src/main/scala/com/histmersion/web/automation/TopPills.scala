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
import web.shell.{ResearchSection, Route}

import com.raquo.laminar.api.L.*

final class TopPills(go: Route => Unit, transport: Fetcher, ticks: EventStream[Unit]):
  def element(held: Entitlements): HtmlElement =
    held.allowed[Permission.ResearchRead].fold(span()) { allowed =>
      given Allowed[Permission.ResearchRead] = allowed
      val autopilot = Request.of(AutopilotOperations, AutopilotOperations.ShowAutopilot, transport)
      val runs = Request.of(RunOperations, RunOperations.Counts, transport)
      val digest = Request.of(ApprovalOperations, ApprovalOperations.Digest, transport)
      def load(): Unit =
        autopilot.run(())
        runs.run(TopPills.moving)
        digest.run(())
      val agents = autopilot.state
        .map(_.shown.map(_.mode))
        .combineWith(runs.state.map(_.shown.map(_.total)))
        .distinct
      val open = digest.state.map(_.shown.map(_.total)).distinct
      span(
        Classes.of(Class.BtnGroup),
        button(
          typ := "button",
          Classes.of(Class.Pill),
          aria.label <-- agents.map(TopPills.agentsLine.tupled),
          title <-- agents.map(TopPills.agentsLine.tupled),
          span(
            Classes.of(Class.PillDot),
            Classes.when(agents.map((_, moving) => TopPills.busy(moving)), Class.IsOn),
            Classes.when(agents.map((mode, moving) => TopPills.paused(mode, moving)), Class.IsPaused)
          ),
          span(Classes.of(Class.PillText), child.text <-- agents.map(TopPills.agentsLine.tupled)),
          onClick --> (_ => go(Route.Activity(Activity.Tab.Running)))
        ),
        child <-- open.map(total =>
          TopPills
            .decisionsLine(total)
            .fold(emptyNode)(line =>
              button(
                typ := "button",
                Classes.of(Class.Pill, Class.PillAttn),
                aria.label := line,
                title := line,
                span(Classes.of(Class.PillLong), line),
                span(Classes.of(Class.PillShort), aria.hidden := true, TopPills.decisionsShort(total)),
                span(Classes.of(Class.PillCount), aria.hidden := true, total.fold("")(TopPills.written(_))),
                onClick --> (_ => go(Route.Research(ResearchSection.Decisions)))
              )
            )
        ),
        ticks --> (_ => load()),
        onMountCallback(_ => load())
      )
    }

object TopPills:
  private def written[A](value: A)(using dom: DomValue[A]): String = dom.write(value)

  def moving: List[RunInfo.Status] = List(RunInfo.Status("queued"), RunInfo.Status("running"))

  def busy(moving: Option[RunInfo.Count]): Boolean = moving.exists(_ != RunInfo.Count(0))

  def agentsLine(mode: Option[AutopilotInfo.Mode], moving: Option[RunInfo.Count]): String =
    val state = mode.fold("Agents")(found =>
      written(found) match
        case "pause"  => "Agents paused"
        case "finish" => "Agents finishing"
        case _        => "Agents working"
    )
    moving.fold(state)(count => s"$state · ${written(count)} running")

  def paused(mode: Option[AutopilotInfo.Mode], moving: Option[RunInfo.Count]): Boolean =
    mode.map(written(_)).exists(found => found == "pause" || (found == "finish" && !busy(moving)))

  def decisionsLine(total: Option[Approval.Count]): Option[String] = total match
    case Some(count) if count == Approval.Count(1) => Some("1 needs your decision")
    case Some(count) if count != Approval.Count(0) => Some(s"${written(count)} need your decision")
    case Some(_) | None                            => None

  def decisionsShort(total: Option[Approval.Count]): String = total match
    case Some(count) if count == Approval.Count(1) => "1 needs you"
    case Some(count)                               => s"${written(count)} need you"
    case None                                      => ""
