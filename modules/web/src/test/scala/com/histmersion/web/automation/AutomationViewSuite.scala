package com.histmersion
package web.automation

import api.automation.agents.RunInfo
import api.automation.approvals.Approval
import api.automation.autopilot.AutopilotInfo
import api.automation.goals.Goal
import api.automation.managers.ManagerInfo
import api.automation.scheduler.SchedulerInfo
import api.kernel.operation.Permission
import api.samples.automation.AutomationSamples
import web.activity.ActivitySuite
import web.automation.AutomationFixtures.{button, buttons, mounted, Recording}
import web.kernel.entitlement.Entitlements
import web.kernel.request.Call
import web.kernel.route.{HashState, Router}
import web.shell.Route
import web.windows.{UiState, WindowKey}

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import com.raquo.laminar.api.L.*
import hearth.kindlings.optics.syntax.*
import munit.FunSuite
import org.scalajs.dom.{window, Event, HTMLInputElement}

import java.time.{Clock, Instant, ZoneOffset}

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

  private val leadingGoal: AutopilotInfo.GoalProgress =
    AutopilotInfo.GoalProgress(
      slug = AutopilotInfo.Text("bronze-age"),
      title = AutopilotInfo.Text("The Bronze Age"),
      stage = AutopilotInfo.Text("seeding"),
      parent = None,
      managers = Vector.empty,
      sources = AutopilotInfo.Count(3),
      articles = AutopilotInfo.Count(1),
      openApprovals = AutopilotInfo.Count(1),
      lastActivity = None,
      doneLastWeek = AutopilotInfo.Count(0),
      open = AutopilotInfo.Count(3),
      etaDays = None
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
      AutomationViewSuite.clock,
      counters = _ => ticks,
      polls = _ => ticks
    )

  test("the runs list shows each run once with its state, asks the chosen state, and readers get no controls"):
    val transport = Recording(call => config(call).getOrElse((200, writeToString(AutomationSamples.listed))))
    val hash = fresh()
    val view = Automation(
      hash,
      Router[Route],
      _ => (),
      transport,
      AutomationViewSuite.clock,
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
        if call.segments.lastOption.contains("pause") then
          (200, writeToString(AutomationSamples.runIn(RunInfo.Status("paused"))))
        else (200, writeToString(AutomationSamples.listed))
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

  test("a paused run resumes with a raised budget typed beside Resume, or with its own when the field is blank"):
    val transport = Recording(call =>
      config(call).getOrElse((200, writeToString(AutomationSamples.runIn(RunInfo.Status("running")))))
    )
    mounted(RunControls(transport, writer).element(AutomationSamples.runId, RunInfo.Status("paused"), () => ())) {
      container =>
        val field = container.querySelector("input[aria-label='new budget in USD']") match
          case found: HTMLInputElement => found
          case _                       => fail("no budget field")
        field.value = "2.5"
        val _ = field.dispatchEvent(new Event("input"))
        button(container, "Resume").foreach(_.click())
        assertEquals(transport.calls.now().flatMap(_.body), Vector("""{"budgetUsd":2.5}"""))
    }
    mounted(RunControls(transport, writer).element(AutomationSamples.runId, RunInfo.Status("running"), () => ())) {
      container => assertEquals(container.querySelectorAll("input").length, 0)
    }
    assertEquals(RunControls.resumed(" ").budgetUsd, None)
    assertEquals(RunControls.resumed("abc").budgetUsd, None)
    assertEquals(RunControls.budgetHint(None), "budget USD")

  test("a run page shows its steps and trace as text, polls while live and stops once done"):
    val status = Var("running")
    val ticks = new EventBus[Unit]
    val transport = Recording(call =>
      config(call).getOrElse(
        (
          200,
          writeToString(
            RunInfo.Detail(
              run = AutomationSamples.runIn(AutomationFixtures.read[RunInfo.Status](status.now())),
              steps = Vector(AutomationSamples.step)
            )
          )
        )
      )
    )
    mounted(automation(transport, ticks.events).run(AutomationSamples.runId, reader)) { container =>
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
    val edge = AutomationSamples.approvalOf(
      id = Approval.Id(1L),
      kind = Approval.Word("edge"),
      createdAt = AutomationFixtures.read[Approval.At]("2026-12-01T00:00:00Z"),
      state = Approval.Word("open")
    )
    val page = AutomationSamples.approvals
      .modify(_.approvals)
      .setTo(
        Vector(
          AutomationSamples.approvalOf(
            id = Approval.Id(2L),
            kind = Approval.Word("status-change"),
            createdAt = AutomationFixtures.read[Approval.At]("2026-12-02T00:00:00Z"),
            state = Approval.Word("open")
          ),
          edge
        )
      )
      .modify(_.kinds)
      .setTo(Vector(Approval.Facet(value = Approval.Word("edge"), count = Approval.Count(1))))
    val digest = AutomationSamples.digest
    val transport = Recording(call =>
      config(call).getOrElse {
        if call.segments.lastOption.contains("digest") then (200, writeToString(digest))
        else if call.segments.contains("approve") || call.segments.contains("reject") then
          (
            200,
            writeToString(edge.modify(_.state).setTo(Approval.Word("approved")))
          )
        else (200, writeToString(page))
      }
    )
    mounted(automation(transport).decisions(reader)) { container =>
      assert(container.textContent.contains("Waiting for a person: 2 approvals"), container.textContent)
      assert(button(container, "Approve").isEmpty)
    }
    mounted(automation(transport).decisions(writer)) { container =>
      val lists = transport.calls.now().count(_.segments == Vector("api", "agents", "approvals"))
      assertEquals(buttons(container).count(_.textContent == "Approve"), 2)
      buttons(container).find(_.textContent == "Approve").foreach(_.click())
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
              AutomationSamples
                .autopilotIn(AutomationFixtures.read[AutopilotInfo.Mode](mode.now()))
                .modify(_.goals)
                .setTo(Vector(leadingGoal))
            )
          )
        else if call.segments == Vector("api", "agents", "managers") then
          (200, writeToString(AutomationSamples.managers))
        else if call.segments == Vector("api", "goals") then (200, writeToString(AutomationSamples.goals))
        else (404, """{"outcome":"NotFound","problems":[{"group":"test","case":"Missing","text":"not here"}]}""")
      }
    )
    mounted(automation(transport).overview(writer)) { container =>
      assert(container.textContent.contains("Research agents are working"), container.textContent)
      assert(container.textContent.contains("1 of 4 steps"), container.textContent)
      assert(container.textContent.contains("Blocked: waits for your decision"), container.textContent)
      button(container, "Pause now").foreach(_.click())
      assert(container.textContent.contains("Research agents are paused"), container.textContent)
    }

  test("the overview's focus: a writer pins, unpins, sets the cap and goes back to the default; a reader only reads"):
    val transport = Recording(call =>
      config(call).getOrElse {
        if call.segments == Vector("api", "agents", "autopilot", "focus") then
          (200, writeToString(AutomationSamples.focus))
        else if call.segments.contains("autopilot") then (200, writeToString(AutomationSamples.autopilot))
        else if call.segments == Vector("api", "agents", "managers") then
          (200, writeToString(AutomationSamples.managers))
        else if call.segments == Vector("api", "agents", "scheduler") then
          (200, writeToString(AutomationSamples.scheduler))
        else if call.segments == Vector("api", "goals") then (200, writeToString(AutomationSamples.goals))
        else (404, """{"outcome":"NotFound","problems":[{"group":"test","case":"Missing","text":"not here"}]}""")
      }
    )
    def posted: Vector[String] =
      transport.calls.now().filter(call => call.segments.lastOption.contains("focus")).flatMap(_.body)
    mounted(automation(transport).overview(writer)) { container =>
      assert(
        container.textContent.contains("Focus: at most 2 active goals (cap set by a person)"),
        container.textContent
      )
      button(container, "Unpin").foreach(_.click())
      button(container, "Pin").foreach(_.click())
      button(container, "Default").foreach(_.click())
      container.querySelector("input[aria-label='the cap of active goals']") match
        case field: HTMLInputElement =>
          assertEquals(field.value, "2")
          field.value = "3"
          val _ = field.dispatchEvent(new Event("input"))
        case _ => fail("no cap field")
      button(container, "Set cap").foreach(_.click())
      assertEquals(
        posted,
        Vector(
          """{"action":"unpin","goal":"bronze-age","value":null}""",
          """{"action":"pin","goal":"iron-age","value":null}""",
          """{"action":"max","goal":null,"value":null}""",
          """{"action":"max","goal":null,"value":3}"""
        )
      )
    }
    mounted(automation(transport).overview(reader)) { container =>
      assert(container.textContent.contains("pinned by a person"), container.textContent)
      assertEquals(button(container, "Unpin"), None)
      assertEquals(button(container, "Set cap"), None)
    }

  test("the focus's words: the cap, its source, the pin wording and a cap typed"):
    assertEquals(
      SchedulerView.focusHead(AutomationSamples.focus),
      "Focus: at most 2 active goals (cap set by a person)"
    )
    assertEquals(
      SchedulerView.focusHead(AutomationSamples.focus.modify(_.inForce).setTo(SchedulerInfo.Flag(literal = false))),
      "Focus: not in force (cap set by a person)"
    )
    assertEquals(SchedulerView.pinWording(AutomationSamples.focus.active.head)._1, "Unpin")
    assertEquals(SchedulerView.pinWording(AutomationSamples.focus.queued.head)._1, "Pin")
    assertEquals(SchedulerView.capped("abc"), None)
    assertEquals(SchedulerView.capped("-1"), None)
    assertEquals(SchedulerView.capped(" 0 ").flatMap(_.value), Some(SchedulerInfo.Level(0)))

  test("a manager page needs a confirmation to stop and lists its items, hints and events"):
    val detail = AutomationSamples.managerDetail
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
      assert(container.textContent.contains("Seeding manager · Bronze age"), container.textContent)
      assert(container.querySelector("[title='seed:bronze-age']") != null, container.textContent)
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

  test("a writer edits a manager's settings and cron; blank fields go back to the default; a reader gets no form"):
    val detail = AutomationSamples.managerDetail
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
        else if call.body.isDefined then (200, writeToString(detail.manager))
        else (200, writeToString(detail))
      }
    )
    mounted(automation(transport).manager(ManagerInfo.Id("seed:bronze-age"), writer)) { container =>
      def field(name: String): HTMLInputElement = container.querySelector(s"input[aria-label='$name']") match
        case found: HTMLInputElement => found
        case _                       => fail(s"no field $name")
      assertEquals(field("runs at once").placeholder, "2")
      assertEquals(container.querySelectorAll("input[aria-label='watch: sweeps (acquisition, currency)']").length, 0)
      field("runs at once").value = "3"
      val _ = field("runs at once").dispatchEvent(new Event("input"))
      field("cron").value = "@daily"
      val _ = field("cron").dispatchEvent(new Event("input"))
      button(container, "Save settings").foreach(_.click())
      val saved = transport.calls.now().filter(_.body.isDefined)
      assertEquals(saved.map(_.path), Vector("/api/agents/managers/seed%3Abronze-age"))
      assertEquals(saved.flatMap(_.body), Vector("""{"settings":["maxRuns=3"],"cron":"@daily"}"""))
    }
    mounted(automation(transport).manager(ManagerInfo.Id("seed:bronze-age"), reader)) { container =>
      assertEquals(button(container, "Save settings"), None)
    }

  test(
    "the settings form keeps what a person set, offers a watcher's settings only to a watcher, sends a cron only when changed"
  ):
    val manager = AutomationSamples.managerDetail.manager
    assertEquals(
      ManagerPage.values(Vector(ManagerInfo.Spec("max-runs=2"), ManagerInfo.Spec("budgetUsd=0.5"))),
      Map("maxRuns" -> "2", "budgetUsd" -> "0.5")
    )
    assert(!ManagerPage.offered(manager).exists(_._1 == "sweeps"))
    val watcher = manager.modify(_.kind).setTo(ManagerInfo.Kind("watch"))
    assert(ManagerPage.offered(watcher).exists(_._1 == "sweeps"))
    assert(!ManagerPage.offered(watcher).exists(_._1 == "rounds"))
    assertEquals(ManagerPage.update(manager, Map("maxRuns" -> " ", "rounds" -> "4"), "").cron, None)
    assertEquals(
      ManagerPage.update(manager, Map("maxRuns" -> " ", "rounds" -> "4"), "").settings,
      Some(Vector(ManagerInfo.Spec("rounds=4")))
    )
    val timed = manager.modify(_.cron).setTo(Some(ManagerInfo.Cron("@weekly")))
    assertEquals(ManagerPage.update(timed, Map.empty, "").cron, Some(ManagerInfo.Cron("")))
    assertEquals(ManagerPage.update(timed, Map.empty, "@weekly").cron, None)

  test("the pills count running work and waiting decisions and poll on the counters' tick"):
    val ticks = new EventBus[Unit]
    val transport = Recording(call =>
      config(call).getOrElse {
        if call.segments.lastOption.contains("digest") then
          (200, writeToString(AutomationSamples.digest.modify(_.total).setTo(Approval.Count(3))))
        else if call.segments.contains("run-counts") then
          (
            200,
            writeToString(
              RunInfo.Counts(
                RunInfo.Count(1),
                Vector(
                  RunInfo.StateCount(RunInfo.Status("queued"), RunInfo.Count(0)),
                  RunInfo.StateCount(RunInfo.Status("running"), RunInfo.Count(1))
                )
              )
            )
          )
        else (500, "garbled")
      }
    )
    mounted(automation(transport, ticks.events).pills(reader)) { container =>
      assert(container.textContent.contains("1 running"), container.textContent)
      assert(container.textContent.contains("3 need your decision"), container.textContent)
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
      config(call).getOrElse(
        (
          200,
          writeToString(
            AutomationSamples.listedOf(Vector(AutomationSamples.runIn(RunInfo.Status("done"))), RunInfo.Count(1))
          )
        )
      )
    )
    val hash = fresh()
    val view = Automation(
      hash,
      Router[Route],
      key => hash.update(state => state.showing(state.open :+ key)),
      transport,
      AutomationViewSuite.clock,
      counters = _ => EventStream.empty,
      polls = _ => EventStream.empty
    )
    mounted(view.window(WindowKey.Runs, reader)) { container =>
      button(container, "Open window").foreach(_.click())
      assertEquals(hash.now().open, Vector(WindowKey.Run(AutomationSamples.runId)))
    }

object AutomationViewSuite:
  def clock: Clock = Clock.fixed(Instant.parse("2026-12-28T12:00:00Z"), ZoneOffset.UTC)
