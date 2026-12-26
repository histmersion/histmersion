package com.histmersion
package web.automation

import api.automation.agents.RunInfo
import api.automation.approvals.Approval
import api.automation.autopilot.AutopilotInfo
import api.automation.goals.Goal
import api.automation.managers.ManagerInfo
import api.kernel.operation.Permission
import web.activity.ActivitySuite
import web.automation.AutomationFixtures.{button, buttons, mounted, Recording}
import web.kernel.entitlement.Entitlements
import web.kernel.request.Call
import web.kernel.route.{HashState, Router}
import web.shell.Route
import web.windows.{UiState, WindowKey}

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import com.raquo.laminar.api.L.*
import munit.FunSuite
import org.scalajs.dom.window

import scala.scalajs.js.undefined

final class AutomationViewSuite extends FunSuite:
  private val reader = Entitlements.of(Vector(Permission.Name("instance.read"), Permission.Name("research.read")))
  private val writer = Entitlements.of(
    Vector(
      Permission.Name("instance.read"),
      Permission.Name("research.read"),
      Permission.Name("research.write"),
      Permission.Name("settings.read"),
      Permission.Name("settings.write")
    )
  )

  private def fresh(): HashState[UiState] =
    window.history.replaceState(undefined, "", "/research")
    HashState[UiState]

  private def config(call: Call): Option[(Int, String)] =
    Option.when(call.segments == Vector("api", "config"))((200, writeToString(ActivitySuite.config)))

  private def automation(transport: Recording, ticks: EventStream[Unit] = EventStream.empty): Automation =
    val hash = fresh()
    Automation(
      hash,
      Router[Route],
      key => hash.update(state => state.showing(state.open :+ key)),
      transport,
      counters = _ => ticks,
      polls = _ => ticks
    )

  test("the runs list shows each run once with its state, asks the chosen state, and readers get no controls"):
    val transport = Recording(call =>
      config(call).getOrElse((200, writeToString(AutomationFixtures.listed(Vector(AutomationFixtures.run("running"))))))
    )
    val hash = fresh()
    val view = Automation(
      hash,
      Router[Route],
      _ => (),
      transport,
      counters = _ => EventStream.empty,
      polls = _ => EventStream.empty
    )
    mounted(view.runs(RunsView.Scope.Every, reader)) { container =>
      assert(container.textContent.contains("enrich-source · smith2020"), container.textContent)
      assert(container.textContent.contains("Running"), container.textContent)
      assertEquals(container.querySelectorAll("a[href^='/run/']").length, 1)
      assert(button(container, "Pause").isEmpty)
      button(container, "Problem").foreach(_.click())
      assertEquals(hash.now().runs.status, Some(RunInfo.Status("failed")))
      assert(
        transport.calls
          .now()
          .exists(call => call.segments == Vector("api", "agents", "runs") && call.query.contains("status" -> "failed"))
      )
    }

  test("a writer pauses a running run and the list asks again"):
    val transport = Recording(call =>
      config(call).getOrElse {
        if call.segments.lastOption.contains("pause") then (200, writeToString(AutomationFixtures.run("paused")))
        else (200, writeToString(AutomationFixtures.listed(Vector(AutomationFixtures.run("running")))))
      }
    )
    mounted(automation(transport).runs(RunsView.Scope.Running, writer)) { container =>
      val asked = transport.calls.now().count(_.segments == Vector("api", "agents", "runs"))
      button(container, "Pause").foreach(_.click())
      assert(transport.calls.now().exists(_.segments.lastOption.contains("pause")))
      assertEquals(transport.calls.now().count(_.segments == Vector("api", "agents", "runs")), asked + 1)
      assert(
        transport.calls
          .now()
          .exists(call => call.query.contains("status" -> "queued") && call.query.contains("status" -> "running"))
      )
    }

  test("a run page shows its steps and trace as text, polls while live and stops once done"):
    val status = Var("running")
    val ticks = new EventBus[Unit]
    val transport = Recording(call =>
      config(call).getOrElse(
        (
          200,
          writeToString(
            RunInfo.Detail(run = AutomationFixtures.run(status.now()), steps = Vector(AutomationFixtures.step("done")))
          )
        )
      )
    )
    mounted(automation(transport, ticks.events).run(AutomationFixtures.runId, reader)) { container =>
      assert(container.textContent.contains("read"), container.textContent)
      assert(container.textContent.contains("<b>not markup</b>"), container.textContent)
      assertEquals(container.querySelectorAll("pre b").length, 0)
      assert(container.querySelector("a[href='/manager/enrich']") != null)
      def shows(): Int = transport.calls.now().count(_.segments.contains("runs"))
      val before = shows()
      ticks.emit(())
      assertEquals(shows(), before + 1)
      status.set("done")
      ticks.emit(())
      val ended = shows()
      ticks.emit(())
      assertEquals(shows(), ended)
    }

  test("decisions: the digest counts them, a writer accepts one and the list reloads, a reader sees no Accept"):
    val page = Approval.Page(
      approvals = Vector(
        AutomationFixtures.approval(2L, kind = "status-change", created = "2026-12-02T00:00:00Z"),
        AutomationFixtures.approval(1L, kind = "edge", created = "2026-12-01T00:00:00Z")
      ),
      next = None,
      states = Vector.empty,
      kinds = Vector(Approval.Facet(value = Approval.Word("edge"), count = Approval.Count(1))),
      decidedBy = Vector.empty
    )
    val digest = Approval.Digest(
      at = AutomationFixtures.read[Approval.At]("2026-12-03T00:00:00Z"),
      total = Approval.Count(2),
      kinds = Vector.empty
    )
    val transport = Recording(call =>
      config(call).getOrElse {
        if call.segments.lastOption.contains("digest") then (200, writeToString(digest))
        else if call.segments.contains("approve") || call.segments.contains("reject") then
          (
            200,
            writeToString(
              AutomationFixtures.approval(1L, kind = "edge", created = "2026-12-01T00:00:00Z", state = "approved")
            )
          )
        else (200, writeToString(page))
      }
    )
    mounted(automation(transport).decisions(reader)) { container =>
      assert(container.textContent.contains("2 decisions wait for you."), container.textContent)
      assert(button(container, "Accept").isEmpty)
    }
    mounted(automation(transport).decisions(writer)) { container =>
      val lists = transport.calls.now().count(_.segments == Vector("api", "agents", "approvals"))
      assertEquals(buttons(container).count(_.textContent == "Accept"), 2)
      buttons(container).find(_.textContent == "Accept").foreach(_.click())
      assert(transport.calls.now().exists(call => call.segments.contains("approve")), transport.calls.now().map(_.path))
      assert(transport.calls.now().count(_.segments == Vector("api", "agents", "approvals")) > lists)
    }

  test("the overview's agent control switches the mode and reads the state again"):
    val mode = Var("working")
    val transport = Recording(call =>
      config(call).getOrElse {
        if call.segments.contains("autopilot") then
          if call.body.isDefined then mode.set("pause")
          (
            200,
            writeToString(
              AutopilotInfo(
                mode = AutomationFixtures.read[AutopilotInfo.Mode](mode.now()),
                changedBy = None,
                changedAt = None,
                drainSince = None,
                drainedAt = None,
                paused = Vector.empty,
                cadences = Vector.empty,
                decisions = Vector.empty,
                goalPlans = AutopilotInfo.Text("manual"),
                digestHour = AutopilotInfo.Count(8),
                goals = Vector.empty
              )
            )
          )
        else if call.segments == Vector("api", "agents", "managers") then
          (
            200,
            writeToString(
              ManagerInfo.List(
                Vector(AutomationFixtures.manager(id = "seed:bronze-age", state = "active", goal = Some("bronze-age")))
              )
            )
          )
        else if call.segments == Vector("api", "goals") then
          (
            200,
            writeToString(
              Goal.List(
                total = Goal.Count(1),
                goals = Vector(
                  Goal(
                    slug = Goal.Slug("bronze-age"),
                    title = Goal.Title("The Bronze Age"),
                    status = Goal.Status("seeding"),
                    notes = None,
                    tags = Vector.empty,
                    regions = Vector.empty,
                    periodStart = None,
                    periodEnd = None,
                    parentSlug = None,
                    updatedAt = AutomationFixtures.read[Goal.At]("2026-12-20T12:00:00Z"),
                    creator = AutomationFixtures.creation,
                    createdAt = AutomationFixtures.read[Goal.At]("2026-12-20T12:00:00Z")
                  )
                ),
                offset = Goal.Count(0),
                next = None
              )
            )
          )
        else (404, """{"outcome":"NotFound","problems":[{"group":"test","case":"Missing","text":"not here"}]}""")
      }
    )
    mounted(automation(transport).overview(writer)) { container =>
      assert(container.textContent.contains("The agents are working"), container.textContent)
      assert(container.textContent.contains("1 of 4 steps"), container.textContent)
      button(container, "Paused").foreach(_.click())
      assert(container.textContent.contains("The agents are paused"), container.textContent)
    }

  test("a manager page needs a confirmation to stop and lists its items, hints and events"):
    val detail = ManagerInfo.Detail(
      manager = AutomationFixtures.manager(id = "seed:bronze-age", state = "active", goal = Some("bronze-age")),
      current = Vector.empty,
      hints = Vector.empty,
      events = Vector.empty
    )
    val transport = Recording(call =>
      config(call).getOrElse {
        if call.segments.lastOption.contains("items") then
          (
            200,
            writeToString(
              ManagerInfo.ItemPage(
                items = Vector.empty,
                total = ManagerInfo.Count(0),
                offset = ManagerInfo.Count(0),
                limit = ManagerInfo.Count(20)
              )
            )
          )
        else if call.segments.lastOption.contains("stop") then (200, writeToString(detail.manager))
        else (200, writeToString(detail))
      }
    )
    mounted(automation(transport).manager(ManagerInfo.Id("seed:bronze-age"), writer)) { container =>
      assert(container.textContent.contains("seed:bronze-age"), container.textContent)
      assert(container.textContent.contains("Nothing in flight."), container.textContent)
      assert(
        transport.calls.now().exists(_.path == "/api/agents/managers/seed%3Abronze-age"),
        transport.calls.now().map(_.path)
      )
      button(container, "Stop").foreach(_.click())
      assert(!transport.calls.now().exists(_.segments.lastOption.contains("stop")))
      buttons(container).filter(_.textContent == "Stop").lastOption.foreach(_.click())
      assert(transport.calls.now().exists(_.segments.lastOption.contains("stop")))
    }

  test("the pills count running work and waiting decisions and poll on the counters' tick"):
    val ticks = new EventBus[Unit]
    val transport = Recording(call =>
      config(call).getOrElse {
        if call.segments.lastOption.contains("digest") then
          (
            200,
            writeToString(
              Approval.Digest(
                at = AutomationFixtures.read[Approval.At]("2026-12-03T00:00:00Z"),
                total = Approval.Count(3),
                kinds = Vector.empty
              )
            )
          )
        else if call.segments.contains("runs") then
          (200, writeToString(AutomationFixtures.listed(Vector(AutomationFixtures.run("running")))))
        else (500, "garbled")
      }
    )
    mounted(automation(transport, ticks.events).pills(reader)) { container =>
      assert(container.textContent.contains("1 running"), container.textContent)
      assert(container.textContent.contains("3 decisions wait"), container.textContent)
      val before = transport.calls.now().size
      ticks.emit(())
      assertEquals(transport.calls.now().size, before + 3)
    }
    mounted(automation(transport).pills(Entitlements.of(Vector(Permission.Name("instance.read"))))) { container =>
      assertEquals(buttons(container).size, 0)
    }

  test("a goal's schedules list and a writer saves a new one"):
    val schedules = ManagerInfo.Schedules(Vector.empty)
    val transport = Recording(call =>
      config(call).getOrElse {
        if call.body.isDefined then
          (
            200,
            writeToString(
              ManagerInfo.Schedule(
                goal = Goal.Slug("bronze-age"),
                sweep = ManagerInfo.Sweep("acquisition"),
                cron = Some(ManagerInfo.Cron("0 3 * * *")),
                enabled = ManagerInfo.Flag(literal = true),
                budgetUsd = None,
                next = None,
                lastRun = None,
                lastRunAt = None,
                note = ManagerInfo.Text(""),
                source = ManagerInfo.Text("saved")
              )
            )
          )
        else (200, writeToString(schedules))
      }
    )
    mounted(automation(transport).schedules(Goal.Slug("bronze-age"), writer)) { container =>
      assert(container.textContent.contains("No sweep is scheduled for this goal."), container.textContent)
      val lists = transport.calls.now().count(_.body.isEmpty)
      button(container, "Save schedule").foreach(_.click())
      assert(transport.calls.now().exists(_.body.isDefined))
      assert(transport.calls.now().count(_.body.isEmpty) > lists)
    }
    mounted(automation(transport).schedules(Goal.Slug("bronze-age"), reader)) { container =>
      assert(button(container, "Save schedule").isEmpty)
    }

  test("windows open run and manager windows from the lists"):
    val transport = Recording(call =>
      config(call).getOrElse((200, writeToString(AutomationFixtures.listed(Vector(AutomationFixtures.run("done"))))))
    )
    val hash = fresh()
    val view = Automation(
      hash,
      Router[Route],
      key => hash.update(state => state.showing(state.open :+ key)),
      transport,
      counters = _ => EventStream.empty,
      polls = _ => EventStream.empty
    )
    mounted(view.window(WindowKey.Runs, reader)) { container =>
      button(container, "Open window").foreach(_.click())
      assertEquals(hash.now().open, Vector(WindowKey.Run(AutomationFixtures.runId)))
    }
