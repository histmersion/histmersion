package com.histmersion
package web.activity

import api.automation.activity.ActivityPage
import api.automation.activity.ActivityPage.Entry
import api.automation.agents.RunInfo
import api.jobs.JobInfo
import api.kernel.ApiKey
import api.kernel.operation.Permission
import kernel.boundary.dom.DomValue
import web.activity.Activity.Tab as ActivityTab
import web.kernel.entitlement.Entitlements
import web.kernel.request.{Call, Fetcher}
import web.kernel.route.{HashState, Router}
import web.shell.Route
import web.windows.UiState

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import com.raquo.laminar.api.L.*
import hearth.kindlings.optics.syntax.*
import munit.FunSuite
import org.scalajs.dom.{document, window, Element, HTMLElement}

import scala.scalajs.js.undefined

final class FeedSuite extends FunSuite:
  import FeedSuite.*

  private val reader = Entitlements.of(Vector(Permission.Name("research.read")))

  private def mounted(transport: Fetcher)(run: Element => Unit): Unit =
    window.history.replaceState(undefined, "", "/research/activity")
    val container = document.createElement("div")
    val _ = document.body.appendChild(container)
    val view = Activity(HashState[UiState], Router[Route], transport, ActivitySuite.clock, _ => EventStream.empty)
    val root = render(container, view.element(ActivityTab.Everything, reader))
    try run(container)
    finally
      val _ = root.unmount()
      val _ = document.body.removeChild(container)

  test("a run reads as what is going on, a note as its text, a decision as yours; a failure is a problem"):
    assertEquals(Feed.when(run), "Running")
    assertEquals(Feed.when(run.modify(_.state).setTo(Some(Entry.State("failed")))), "Problem · 2026-12-23 10:15")
    assertEquals(Feed.when(run.modify(_.state).setTo(Some(Entry.State("done")))), "Done · 2026-12-23 10:15")
    assertEquals(Feed.when(note), "Note · 2026-12-23 10:15")
    assertEquals(Feed.headline(run), "enrich-source — smith2020")
    assertEquals(Feed.headline(note), "enriched smith2020")
    assertEquals(Feed.troubled(run.modify(_.state).setTo(Some(Entry.State("failed")))), true)
    assertEquals(Feed.troubled(run), false)

  test("Everything lists the merged feed and asks for the next older page with the cursor it gave"):
    val calls = Var(Vector.empty[Call])
    val transport = new Fetcher:
      def open(key: ApiKey): EventStream[Fetcher.Answer] = EventStream.empty
      def send(call: Call): EventStream[Fetcher.Answer] =
        calls.update(_ :+ call)
        val body =
          if call.segments == Vector("api", "config") then writeToString(ActivitySuite.config)
          else if call.query.contains("before" -> "older") then writeToString(page(Vector(note), None))
          else writeToString(page(Vector(run), Some(ActivityPage.Cursor("older"))))
        EventStream.fromValue(Fetcher.Answer.Answered(200, body))
    mounted(transport) { container =>
      assert(calls.now().exists(_.segments == Vector("api", "activity")), calls.now().toString)
      assert(container.textContent.contains("enrich-source — smith2020"), container.textContent)
      assert(container.textContent.contains("1 running now"), container.textContent)
      val buttons = container.querySelectorAll("button")
      Vector.tabulate(buttons.length)(buttons(_)).find(_.textContent == "Show older") match
        case Some(button: HTMLElement) => button.click()
        case _                         => fail("no Show older")
      assert(calls.now().exists(_.query.contains("before" -> "older")), calls.now().toString)
      assert(container.textContent.contains("enriched smith2020"), container.textContent)
      assertEquals(container.querySelectorAll(".activity-row").length, 2)
    }

  test("a row: its first words, what it was, its error on a line of its own, and controls for a run that goes"):
    val failed = run
      .modify(_.state)
      .setTo(Some(Entry.State("failed")))
      .modify(_.error)
      .setTo(Some(Entry.Text("the model did not answer")))
      .modify(_.key)
      .setTo(Entry.Key("run:failed"))
    val transport = Fetcher.scripted(call =>
      Fetcher.Answer.Answered(
        200,
        if call.segments == Vector("api", "config") then writeToString(ActivitySuite.config)
        else writeToString(page(Vector(run, failed), None))
      )
    )
    val controlled = Var(Vector.empty[String])
    val allowed = Entitlements.of(Vector(Permission.Name("research.read"))).allowed[Permission.ResearchRead].get
    val feed = Feed(
      Router[Route],
      transport,
      allowed,
      Some((_, status, _) =>
        controlled.update(_ :+ summon[DomValue[RunInfo.Status]].write(status))
        span("controls")
      )
    )
    window.history.replaceState(undefined, "", "/research/activity")
    val container = document.createElement("div")
    val _ = document.body.appendChild(container)
    val root = render(container, feed.full(None, EventStream.empty))
    try
      val rows = container.querySelectorAll(".activity-row")
      assertEquals(rows.length, 2)
      assertEquals(rows(0).querySelector(".activity-when").textContent, "Running")
      assertEquals(rows(0).querySelector(".activity-actions").textContent, "controls")
      assert(rows(1).classList.contains("is-problem"))
      assertEquals(rows(1).querySelector(".activity-error").textContent, "the model did not answer")
      assertEquals(rows(1).querySelectorAll(".activity-actions").length, 0)
      assertEquals(controlled.now(), Vector("running"))
      assertEquals(Feed.controlled(note), None)
    finally
      val _ = root.unmount()
      val _ = document.body.removeChild(container)

  test("Activity's chips: six with the running and problem counts, the detailed lists in the 'In detail' line"):
    val transport = Fetcher.scripted(call =>
      Fetcher.Answer.Answered(
        200,
        if call.segments == Vector("api", "config") then writeToString(ActivitySuite.config)
        else
          writeToString(
            page(Vector.empty, None).modify(_.counts.problemsWeek).setTo(ActivityPage.Count(2))
          )
      )
    )
    mounted(transport) { container =>
      val chips = container.querySelectorAll(".activity-chips a")
      assertEquals(
        Vector.tabulate(chips.length)(chips(_).textContent),
        Vector(
          "Everything",
          "Running now · 1",
          "Agent work",
          "Background jobs",
          "Your actions",
          "Problems · 2 this week"
        )
      )
      assertEquals(
        container.querySelector(".activity-details").textContent,
        "In detail: Every agent run · Every background job · The worklog, by day · Server log"
      )
    }

  test("a background job that goes offers its controls in its row; a finished one does not"):
    val job = note
      .modify(_.kind)
      .setTo(Entry.Kind.Job)
      .modify(_.state)
      .setTo(Some(Entry.State("running")))
    assertEquals(Feed.controlledJob(job).map(_._2), Some(JobInfo.Status.Running))
    assertEquals(Feed.controlledJob(job.modify(_.state).setTo(Some(Entry.State("done")))), None)
    assertEquals(Feed.controlledJob(run), None)

object FeedSuite:
  private def at: ActivityPage.At =
    summon[DomValue[ActivityPage.At]].read("2026-12-23T10:15:30Z").toOption.getOrElse(throw AssertionError("at"))

  def run: Entry = Entry(
    key = Entry.Key("run:01900000-0000-7000-8000-000000000001"),
    kind = Entry.Kind.Run,
    at = at,
    state = Some(Entry.State("running")),
    what = Some(Entry.What("enrich-source")),
    text = None,
    error = None,
    endedAt = None,
    goal = Some(ActivityPage.Goal("rome")),
    job = Some(Entry.Job("01900000-0000-7000-8000-000000000001")),
    by = None,
    citekey = Some(Entry.Citekey("smith2020")),
    article = None,
    queueItem = None,
    queueList = None,
    approval = None,
    target = Some(Entry.Target("smith2020")),
    targetKind = None
  )

  def note: Entry = Entry(
    key = Entry.Key("log:4"),
    kind = Entry.Kind.Log,
    at = at,
    state = None,
    what = None,
    text = Some(Entry.Text("enriched\nsmith2020")),
    error = None,
    endedAt = None,
    goal = None,
    job = Some(Entry.Job("01900000-0000-7000-8000-000000000001")),
    by = Some(Entry.Writer("agent")),
    citekey = None,
    article = None,
    queueItem = Some(Entry.QueueItem(4)),
    queueList = Some(Entry.QueueList("log")),
    approval = None,
    target = None,
    targetKind = None
  )

  def page(entries: Vector[Entry], next: Option[ActivityPage.Cursor]): ActivityPage =
    ActivityPage(
      entries = entries,
      next = next,
      counts = ActivityPage.Counts(running = ActivityPage.Count(1), problemsWeek = ActivityPage.Count(0))
    )
