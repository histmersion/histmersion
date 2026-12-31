package com.histmersion
package web.activity

import api.automation.worklists.{QueueImported, QueueItem}
import api.jobs.JobInfo
import api.kernel.{ApiKey, BuildId}
import api.kernel.creator.Creation
import api.kernel.operation.Permission
import api.kernel.style.Class
import api.kernel.time.Year
import api.log.{LogEvent, LogPage}
import api.samples.jobs.JobsSamples
import api.samples.settings.SettingsSamples
import api.settings.instance.UiConfig
import kernel.boundary.dom.DomValue
import web.activity.Activity.Tab as ActivityTab
import web.kernel.entitlement.Entitlements
import web.kernel.request.{Call, Fetcher}
import web.kernel.route.{Hashed, HashState, Router}
import web.shell.Route
import web.windows.UiState

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import com.raquo.laminar.api.L.*
import hearth.kindlings.optics.syntax.*
import munit.FunSuite
import org.scalajs.dom.{
  document,
  window,
  Element,
  Event,
  HTMLElement,
  HTMLInputElement,
  HTMLSelectElement,
  HTMLTextAreaElement
}

import java.time.{Clock, Instant, ZoneOffset}

import scala.scalajs.js.undefined

final class ActivitySuite extends FunSuite:
  private def mounted(tab: ActivityTab, transport: Fetcher, tick: EventBus[Unit], held: Entitlements)(
      run: Element => Unit
  ): Unit =
    window.history.replaceState(undefined, "", "/research/activity")
    val container = document.createElement("div")
    val _ = document.body.appendChild(container)
    val view = Activity(
      HashState[UiState],
      Router[Route],
      transport,
      ActivitySuite.clock,
      _ => tick.events,
      jobPolls = _ => tick.events
    )
    val root = render(container, view.element(tab, held))
    try run(container)
    finally
      val _ = root.unmount()
      val _ = document.body.removeChild(container)

  private def click(container: Element, label: String): Unit =
    val buttons = container.querySelectorAll("button")
    Vector.tabulate(buttons.length)(buttons(_)).find(_.textContent == label) match
      case Some(button: HTMLElement) => button.click()
      case _                         => fail(s"no button: $label")

  private val reader = Entitlements.of(Vector(Permission.Name("settings.read"), Permission.Name("research.read")))

  test("the activity list pages with the configured size, pauses refresh on older pages and resumes after Clear"):
    val calls = Var(Vector.empty[Call])
    val tick = new EventBus[Unit]
    val first =
      writeToString(LogPage(Vector(ActivitySuite.event("a")), Some(LogPage.Cursor("older")), LogPage.Origin.Database))
    val olderPage = writeToString(LogPage(Vector(ActivitySuite.event("b")), None, LogPage.Origin.Database))
    val transport = new Fetcher:
      def open(key: ApiKey): EventStream[Fetcher.Answer] = EventStream.empty
      def send(call: Call): EventStream[Fetcher.Answer] =
        calls.update(_ :+ call)
        val body = if call.segments == Vector("api", "config") then writeToString(ActivitySuite.config)
        else if call.query.contains("before" -> "older") then olderPage
        else first
        EventStream.fromValue(Fetcher.Answer.Answered(200, body))
    mounted(ActivityTab.Log, transport, tick, reader) { container =>
      assert(container.textContent.contains("MCP tool a"), container.textContent)
      assert(calls.now().exists(_.query.contains("limit" -> "7")))
      val before = calls.now().size
      tick.emit(())
      assertEquals(calls.now().size, before + 1)
      click(container, "Show older")
      assert(container.textContent.contains("MCP tool b"), container.textContent)
      assertEquals(container.querySelectorAll(".activity-row").length, 2)
      val older = calls.now().size
      tick.emit(())
      assertEquals(calls.now().size, older)
      click(container, "Clear")
      val cleared = calls.now().size
      tick.emit(())
      assertEquals(calls.now().size, cleared + 1)
      assertEquals(container.querySelectorAll(".activity-row").length, 1)
    }
    val unmounted = calls.now().size
    tick.emit(())
    assertEquals(calls.now().size, unmounted)

  test("Problems selects the structured problem kind and shows the file fallback"):
    val calls = Var(Vector.empty[Call])
    val transport = new Fetcher:
      def open(key: ApiKey): EventStream[Fetcher.Answer] = EventStream.empty
      def send(call: Call): EventStream[Fetcher.Answer] =
        calls.update(_ :+ call)
        EventStream.fromValue(
          Fetcher.Answer.Answered(
            200,
            if call.segments == Vector("api", "config") then writeToString(ActivitySuite.config)
            else writeToString(LogPage(Vector.empty, None, LogPage.Origin.File))
          )
        )
    mounted(ActivityTab.Problems, transport, new EventBus[Unit], reader) { container =>
      assert(calls.now().exists(_.query.contains("kind" -> "ProblemRaised")))
      assert(container.textContent.contains("Read from the log file"), container.textContent)
    }

  test("a problem opens its trace context through the shared hash and log request"):
    val calls = Var(Vector.empty[Call])
    val event = ActivitySuite
      .event("problem")
      .modify(_.what)
      .setTo(LogEvent.What.ProblemRaised(Some(LogEvent.ProblemId("problem one")), LogEvent.ProblemCase("Unavailable")))
    val transport = new Fetcher:
      def open(key: ApiKey): EventStream[Fetcher.Answer] = EventStream.empty
      def send(call: Call): EventStream[Fetcher.Answer] =
        calls.update(_ :+ call)
        EventStream.fromValue(
          Fetcher.Answer.Answered(
            200,
            if call.segments == Vector("api", "config") then writeToString(ActivitySuite.config)
            else writeToString(LogPage(Vector(event), None, LogPage.Origin.Database))
          )
        )
    mounted(ActivityTab.Log, transport, new EventBus[Unit], reader) { container =>
      click(container, "Problem context")
      assertEquals(calls.now().last.query.filter(_._1 == "problem"), Vector("problem" -> "problem one"))
      assert(!calls.now().last.query.exists(_._1 == "kind"))
      assert(window.location.hash.contains("logProblem=problem%20one"), window.location.hash)
    }

  test("a reader without log permission sends no log request, and the missing jobs tab does not invent an operation"):
    val calls = Var(Vector.empty[Call])
    val transport = new Fetcher:
      def open(key: ApiKey): EventStream[Fetcher.Answer] = EventStream.empty
      def send(call: Call): EventStream[Fetcher.Answer] =
        calls.update(_ :+ call)
        EventStream.fromValue(Fetcher.Answer.Answered(200, writeToString(ActivitySuite.config)))
    mounted(ActivityTab.Everything, transport, new EventBus[Unit], Entitlements.none) { container =>
      assert(container.textContent.contains("not permitted"), container.textContent)
    }
    mounted(ActivityTab.Log, transport, new EventBus[Unit], Entitlements.none) { container =>
      assert(container.textContent.contains("not permitted"), container.textContent)
    }
    mounted(ActivityTab.JobList, transport, new EventBus[Unit], Entitlements.none) { container =>
      assert(container.textContent.contains("not permitted"), container.textContent)
    }
    assert(calls.now().forall(_.segments == Vector("api", "config")))

  test("changing a filter supersedes a pending page; a delayed old answer cannot replace it"):
    val old = new EventBus[Fetcher.Answer]
    val fresh = new EventBus[Fetcher.Answer]
    val transport = new Fetcher:
      def open(key: ApiKey): EventStream[Fetcher.Answer] = EventStream.empty
      def send(call: Call): EventStream[Fetcher.Answer] =
        if call.segments == Vector("api", "config") then
          EventStream.fromValue(Fetcher.Answer.Answered(200, writeToString(ActivitySuite.config)))
        else if call.query.contains("job" -> "new-job") then fresh.events.take(1)
        else old.events.take(1)
    mounted(ActivityTab.Log, transport, new EventBus[Unit], reader) { container =>
      container.querySelector("input[aria-label='Job']") match
        case input: HTMLInputElement =>
          input.value = "new-job"
          val _ = input.dispatchEvent(new Event("change"))
        case _ => fail("no job filter")
      fresh.emit(
        Fetcher.Answer
          .Answered(200, writeToString(LogPage(Vector(ActivitySuite.event("new")), None, LogPage.Origin.Database)))
      )
      old.emit(
        Fetcher.Answer
          .Answered(200, writeToString(LogPage(Vector(ActivitySuite.event("stale")), None, LogPage.Origin.Database)))
      )
      assert(container.textContent.contains("MCP tool new"), container.textContent)
      assert(!container.textContent.contains("MCP tool stale"), container.textContent)
      assert(window.location.hash.contains("logJob=new-job"), window.location.hash)
    }

  test("the worklog is grouped by day, polls only while mounted and hides the add form from readers"):
    val reads = Var(0)
    val ticks = new EventBus[Unit]
    val transport = new Fetcher:
      def open(key: ApiKey): EventStream[Fetcher.Answer] = EventStream.empty
      def send(call: Call): EventStream[Fetcher.Answer] =
        val body = if call.segments == Vector("api", "config") then writeToString(ActivitySuite.config)
        else
          reads.update(_ + 1)
          writeToString(ActivitySuite.worklog)
        EventStream.fromValue(Fetcher.Answer.Answered(200, body))
    mounted(ActivityTab.Worklog, transport, ticks, reader) { container =>
      val headings = container.querySelectorAll("h2")
      assertEquals(Vector.tabulate(headings.length)(headings(_).textContent), Vector("2026-12-20", "2026-12-19"))
      assertEquals(container.querySelectorAll("textarea").length, 0)
      val before = reads.now()
      ticks.emit(())
      assertEquals(reads.now(), before + 1)
    }
    val stopped = reads.now()
    ticks.emit(())
    assertEquals(reads.now(), stopped)

  test("only a writer can append to the worklog; a successful append reloads it and clears the entry"):
    val writes = Var(Vector.empty[Call])
    val transport = new Fetcher:
      def open(key: ApiKey): EventStream[Fetcher.Answer] = EventStream.empty
      def send(call: Call): EventStream[Fetcher.Answer] =
        val body = if call.segments == Vector("api", "config") then writeToString(ActivitySuite.config)
        else if call.body.nonEmpty then
          writes.update(_ :+ call)
          writeToString(ActivitySuite.worklog.items.head)
        else writeToString(ActivitySuite.worklog)
        EventStream.fromValue(Fetcher.Answer.Answered(200, body))
    val writer = Entitlements.of(Vector(Permission.Name("research.read"), Permission.Name("research.write")))
    mounted(ActivityTab.Worklog, transport, new EventBus[Unit], writer) { container =>
      container.querySelector("textarea") match
        case area: HTMLTextAreaElement =>
          area.value = "A new entry"
          val _ = area.dispatchEvent(new Event("input"))
        case _ => fail("no entry field")
      val _ = container.querySelector("form").dispatchEvent(new Event("submit"))
      assertEquals(writes.now().size, 1)
      assertEquals(writes.now().head.segments, Vector("api", "queue", "log"))
      assert(writes.now().head.body.exists(_.contains("A new entry")))
      assertEquals(writes.now().head.body.map(readFromString[QueueItem.Add](_)).flatMap(_.via), Some(Creation.Via.Web))
      container.querySelector("textarea") match
        case area: HTMLTextAreaElement => assertEquals(area.value, "")
        case _                         => fail("no entry field after adding")
    }

  test("every background job lists its rows, filters by state and kind in the hash and pages older jobs"):
    val calls = Var(Vector.empty[Call])
    val ticks = new EventBus[Unit]
    val transport = new Fetcher:
      def open(key: ApiKey): EventStream[Fetcher.Answer] = EventStream.empty
      def send(call: Call): EventStream[Fetcher.Answer] =
        val body = if call.segments == Vector("api", "config") then writeToString(ActivitySuite.config)
        else
          calls.update(_ :+ call)
          writeToString(JobsSamples.page)
        EventStream.fromValue(Fetcher.Answer.Answered(200, body))
    mounted(ActivityTab.JobList, transport, ticks, reader) { container =>
      val rows = container.querySelectorAll(".activity-row")
      assertEquals(rows.length, 2)
      assert(rows(0).textContent.contains("smith2020 · Ingest · for acquisition item 7"), rows(0).textContent)
      assert(rows(0).textContent.contains("page 12 of 40"), rows(0).textContent)
      assert(rows(0).textContent.contains("started 30 minutes ago · updated 10 minutes ago"), rows(0).textContent)
      assertEquals(rows(0).querySelector(".job-state").textContent, "Running")
      assertEquals(rows(0).querySelector("code").textContent, "smith2020")
      assertEquals(rows(1).querySelector(".job-error").textContent, "The catalogue did not answer.")
      assertEquals(rows(1).querySelector("a").getAttribute("href"), "/job/1c0f7d2b-6e5a-4f3b-9d8c-2b3c4d5e6f70")
      assertEquals(calls.now().last.segments, Vector("api", "jobs"))
      assert(calls.now().last.query.contains("limit" -> "100"), calls.now().last.query)
      click(container, "Failed")
      assert(window.location.hash.contains("jobStatus=failed"), window.location.hash)
      assert(calls.now().last.query.contains("status" -> "failed"), calls.now().last.query)
      container.querySelector("select[aria-label='Job kind']") match
        case select: HTMLSelectElement =>
          assertEquals(select.options.length, 3)
          select.value = "events-import"
          val _ = select.dispatchEvent(new Event("change"))
        case _ => fail("no kind filter")
      assert(window.location.hash.contains("jobKind=events-import"), window.location.hash)
      assert(calls.now().last.query.contains("kind" -> "events-import"), calls.now().last.query)
      click(container, "Show older")
      assert(calls.now().last.query.contains("before" -> "older"), calls.now().last.query)
    }

  test("the job list polls while a job is queued or running, and the Background jobs tab shows the jobs feed"):
    assert(JobList.live(JobInfo.Status.Running))
    assert(JobList.live(JobInfo.Status.Queued))
    assert(!JobList.live(JobInfo.Status.Done))
    assertEquals(JobList.stateClass(JobInfo.Status.Failed), Class.StateMajorsOpen)
    assertEquals(JobList.kindLabel(JobInfo.Kind.EventsImport), "Events import")
    assertEquals(JobList.emptyLine(JobSelection.none), "No background jobs yet.")
    assertEquals(JobList.emptyLine(JobSelection(Some(JobInfo.Status.Paused), None)), "No paused jobs.")
    assertEquals(JobList.emptyLine(JobSelection(None, Some(JobInfo.Kind.Init))), "No jobs match the filter.")
    val shown = summon[Hashed[JobSelection]]
    val chosen = JobSelection(Some(JobInfo.Status.Failed), Some(JobInfo.Kind.Init))
    assertEquals(shown.state(shown.entries(chosen)), chosen)
    val calls = Var(Vector.empty[Call])
    val transport = new Fetcher:
      def open(key: ApiKey): EventStream[Fetcher.Answer] = EventStream.empty
      def send(call: Call): EventStream[Fetcher.Answer] =
        calls.update(_ :+ call)
        val body = if call.segments == Vector("api", "config") then writeToString(ActivitySuite.config)
        else if call.segments == Vector("api", "jobs") then writeToString(JobsSamples.page)
        else """{"entries":[],"next":null}"""
        EventStream.fromValue(Fetcher.Answer.Answered(200, body))
    val ticks = new EventBus[Unit]
    mounted(ActivityTab.JobList, transport, ticks, reader) { _ =>
      val before = calls.now().size
      ticks.emit(())
      assertEquals(calls.now().size, before + 1, "a running job: the list asks again")
    }
    mounted(ActivityTab.Jobs, transport, new EventBus[Unit], reader) { _ =>
      assert(calls.now().exists(call => call.query.contains("show" -> "jobs")), calls.now().map(_.path))
    }

object ActivitySuite:
  def clock: Clock = Clock.fixed(Instant.parse("2026-12-20T12:30:00Z"), ZoneOffset.UTC)

  def worklog: QueueItem.Listing =
    def item(id: QueueItem.Id, day: QueueItem.Topic): QueueItem = QueueItem(
      id = id,
      list = QueueImported.List("log"),
      text = QueueItem.Text("A worklog entry"),
      topic = Some(day),
      status = QueueItem.Status("open"),
      reason = None,
      createdAt = None,
      doneAt = None,
      goal = None,
      createdBy = Some(QueueItem.Job("job-one")),
      closedBy = None,
      creator = None,
      actor = None
    )
    QueueItem.Listing(
      QueueImported.List("log"),
      Vector(
        item(QueueItem.Id(1), QueueItem.Topic("2026-12-19")),
        item(QueueItem.Id(2), QueueItem.Topic("2026-12-20"))
      ),
      Vector.empty,
      Vector.empty,
      None
    )

  def event(id: String): LogEvent = LogEvent(
    summon[DomValue[LogEvent.Id]].read(id).toOption.get,
    LogEvent.At("2026-12-20T12:00:00Z"),
    LogEvent.Trace("trace"),
    None,
    LogEvent.Actor.Server,
    Vector.empty,
    LogEvent.What.ToolCalled(summon[DomValue[LogEvent.Tool]].read(id).toOption.get)
  )

  def config: UiConfig = SettingsSamples.uiConfig
    .modify(_.tiles)
    .setTo(UiConfig.Tiles("/tiles"))
    .modify(_.tilesMaxZoom)
    .setTo(UiConfig.Zoom(10))
    .modify(_.markerRadius)
    .setTo(UiConfig.Pixels(4))
    .modify(_.pageSize)
    .setTo(UiConfig.Rows(7))
    .modify(_.facetSuggestions)
    .setTo(UiConfig.Rows(5))
    .modify(_.treeDepth)
    .setTo(UiConfig.Depth(4))
    .modify(_.treeSamples)
    .setTo(UiConfig.Rows(5))
    .modify(_.maxBuckets)
    .setTo(UiConfig.Limit(500))
    .modify(_.time)
    .setTo(UiConfig.Time(Year(-10000L), Year(2026L), Year(-1200L), Year(1L)))
    .modify(_.events)
    .setTo(UiConfig.Events(UiConfig.Interval(1.0), UiConfig.Interval(1.0), UiConfig.Limit(500), UiConfig.Degrees(0.1)))
    .modify(_.mapTiles)
    .setTo(UiConfig.MapTiles(UiConfig.Zoom(10), UiConfig.Interval(1.0)))
    .modify(_.countersPollSeconds)
    .setTo(UiConfig.Seconds(15))
    .modify(_.jobPollMs)
    .setTo(UiConfig.Millis(3000))
    .modify(_.tilesMuted)
    .setTo(UiConfig.Tiles("/tiles-muted"))
    .modify(_.docsUrl)
    .setTo(UiConfig.Docs("https://example.test/docs"))
    .modify(_.doiResolver)
    .setTo(UiConfig.DoiResolver("https://doi.org/"))
    .modify(_.mapStart)
    .setTo(
      UiConfig.MapStart(
        UiConfig.MapStart.Mode("default"),
        UiConfig.Degrees(0.0),
        UiConfig.Degrees(0.0),
        UiConfig.MapStart.Level(3.0),
        UiConfig.MapStart.Label("World")
      )
    )
    .modify(_.buildId)
    .setTo(BuildId.read("0123456789abcdef0123456789abcdef").get)
