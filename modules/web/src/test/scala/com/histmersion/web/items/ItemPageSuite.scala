package com.histmersion
package web.items

import api.catalogue.events.Event
import api.catalogue.pictures.CardPicture
import api.catalogue.places.Place
import api.jobs.JobInfo
import api.kernel.ApiKey
import api.kernel.operation.Permission
import api.kernel.time.Year
import web.activity.{ActivitySuite, JobList}
import web.kernel.entitlement.Entitlements
import web.kernel.request.{Call, Fetcher}
import web.kernel.route.{HashState, Router}
import web.shell.Route
import web.windows.UiState

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import com.raquo.laminar.api.L.*
import munit.FunSuite
import org.scalajs.dom.{document, window, Element, HTMLElement}

import scala.scalajs.js.undefined

final class ItemPageSuite extends FunSuite:
  private def mounted(element: HtmlElement)(run: Element => Unit): Unit =
    val container = document.createElement("div")
    val _ = document.body.appendChild(container)
    val root = render(container, element)
    try run(container)
    finally
      val _ = root.unmount()
      val _ = document.body.removeChild(container)

  private def job(status: JobInfo.Status): JobInfo = JobInfo(
    id = JobInfo.Id("job one"),
    kind = JobInfo.Kind.Init,
    status = status,
    citekey = Some(JobInfo.Citekey("source&one")),
    progress = Some(JobInfo.Progress("Imported reference data")),
    problems = None,
    sha256 = None,
    createdAt = JobInfo.CreatedAt("2026-12-20T12:00:00Z"),
    updatedAt = JobInfo.UpdatedAt("2026-12-20T12:01:00Z"),
    acquireItem = None,
    detail = None
  )

  test(
    "a job page reads its encoded id, displays progress and source, polls while mounted and hides write controls from readers"
  ):
    val calls = Var(Vector.empty[Call])
    val ticks = new EventBus[Unit]
    val running = writeToString(job(JobInfo.Status.Running))
    val transport = new Fetcher:
      def open(key: ApiKey): EventStream[Fetcher.Answer] = EventStream.empty
      def send(call: Call): EventStream[Fetcher.Answer] =
        calls.update(_ :+ call)
        EventStream.fromValue(
          Fetcher.Answer.Answered(
            200,
            if call.segments == Vector("api", "config") then writeToString(ActivitySuite.config)
            else running
          )
        )
    val reader = Entitlements.of(Vector(Permission.Name("settings.read")))
    mounted(ItemPage(reader, transport, _ => ticks.events).job(JobInfo.Id("job one"))) { container =>
      assert(container.textContent.contains("Imported reference data"), container.textContent)
      assertEquals(container.querySelector("a[href^='/source/']").getAttribute("href"), "/source/source%26one")
      assert(calls.now().exists(_.path == "/api/jobs/job%20one"))
      assertEquals(container.querySelectorAll("button").length, 0)
      val before = calls.now().size
      ticks.emit(())
      assertEquals(calls.now().size, before + 1)
    }
    val stopped = calls.now().size
    ticks.emit(())
    assertEquals(calls.now().size, stopped)

  test("a job page shows the job's kind in words and its row of the jobs list, with what it wrote to the lists"):
    val transport = Fetcher.scripted(call =>
      Fetcher.Answer.Answered(
        200,
        if call.segments == Vector("api", "config") then writeToString(ActivitySuite.config)
        else writeToString(job(JobInfo.Status.Done))
      )
    )
    val reader = Entitlements.of(Vector(Permission.Name("settings.read")))
    window.history.replaceState(undefined, "", "/job/one")
    val list = JobList(HashState[UiState], Router[Route], transport, ActivitySuite.clock, EventStream.empty)
    val page = ItemPage(reader, transport, _ => EventStream.empty)
      .job(JobInfo.Id("job one"), p("In the lists"), Some(found => list.card(found)))
    mounted(page) { container =>
      assertEquals(container.querySelector("h1").textContent, "Init")
      assertEquals(container.querySelector(".job-state").textContent, "Done")
      assert(container.textContent.contains("started 30 minutes ago · updated 29 minutes ago"), container.textContent)
      assertEquals(container.querySelector("a[href^='/source/']").getAttribute("href"), "/source/source%26one")
      assert(container.textContent.contains("In the lists"))
    }

  test("a poll keeps the job's controls and their status lines, and polling stops once the job has ended"):
    val status = Var(JobInfo.Status.Running)
    val ticks = new EventBus[Unit]
    val calls = Var(0)
    val transport = new Fetcher:
      def open(key: ApiKey): EventStream[Fetcher.Answer] = EventStream.empty
      def send(call: Call): EventStream[Fetcher.Answer] = EventStream.fromValue {
        if call.segments == Vector("api", "config") then
          Fetcher.Answer.Answered(200, writeToString(ActivitySuite.config))
        else if call.segments.lastOption.contains("cancel") then
          Fetcher.Answer.Answered(
            409,
            """{"outcome":"Conflict","problems":[{"group":"jobs","case":"CannotStop","text":"Not now"}]}"""
          )
        else
          calls.update(_ + 1)
          Fetcher.Answer.Answered(200, writeToString(job(status.now())))
      }
    val writer = Entitlements.of(Vector(Permission.Name("settings.read"), Permission.Name("settings.write")))
    mounted(ItemPage(writer, transport, _ => ticks.events).job(JobInfo.Id("job one"))) { container =>
      def control(label: String): HTMLElement =
        val buttons = container.querySelectorAll("button")
        Vector.tabulate(buttons.length)(buttons(_)).find(_.textContent == label) match
          case Some(button: HTMLElement) => button
          case _                         => fail(s"no button: $label")
      val pause = control("Pause")
      control("Cancel").click()
      ticks.emit(())
      assert(control("Pause") eq pause)
      assert(container.textContent.contains("Not now"), container.textContent)
      status.set(JobInfo.Status.Done)
      ticks.emit(())
      val ended = calls.now()
      ticks.emit(())
      assertEquals(calls.now(), ended)
      assert(!ItemPage.live(JobInfo.Status.Done) && ItemPage.live(JobInfo.Status.Queued))
    }

  test("terminal and unknown states have no controls; running, paused and queued states offer only their actions"):
    assertEquals(ItemPage.actions(JobInfo.Status.Running), Vector(ItemPage.Action.Pause, ItemPage.Action.Cancel))
    assertEquals(ItemPage.actions(JobInfo.Status.Paused), Vector(ItemPage.Action.Resume, ItemPage.Action.Cancel))
    assertEquals(ItemPage.actions(JobInfo.Status.Queued), Vector(ItemPage.Action.Cancel))
    Vector(JobInfo.Status.Done, JobInfo.Status.Failed, JobInfo.Status.Cancelled, JobInfo.Status("future")).foreach(
      status => assertEquals(ItemPage.actions(status), Vector.empty)
    )

  test("a writer can pause and resume a job; a refused control keeps its reason visible"):
    val status = Var(JobInfo.Status.Running)
    val controls = Var(Vector.empty[String])
    val running = writeToString(job(JobInfo.Status.Running))
    val paused = writeToString(job(JobInfo.Status.Paused))
    val transport = new Fetcher:
      def open(key: ApiKey): EventStream[Fetcher.Answer] = EventStream.empty
      def send(call: Call): EventStream[Fetcher.Answer] = EventStream.fromValue {
        if call.segments == Vector("api", "config") then
          Fetcher.Answer.Answered(200, writeToString(ActivitySuite.config))
        else if call.segments.lastOption.contains("cancel") then
          controls.update(_ :+ "cancel")
          Fetcher.Answer.Answered(
            409,
            """{"outcome":"Conflict","problems":[{"group":"jobs","case":"CannotStop","text":"This job cannot be stopped"}]}"""
          )
        else
          call.segments.lastOption match
            case Some("pause")  => status.set(JobInfo.Status.Paused); controls.update(_ :+ "pause")
            case Some("resume") => status.set(JobInfo.Status.Running); controls.update(_ :+ "resume")
            case _              => ()
          Fetcher.Answer.Answered(200, if status.now() == JobInfo.Status.Paused then paused else running)
      }
    val writer = Entitlements.of(Vector(Permission.Name("settings.read"), Permission.Name("settings.write")))
    mounted(ItemPage(writer, transport, _ => EventStream.empty).job(JobInfo.Id("job one"))) { container =>
      def click(label: String): Unit =
        val buttons = container.querySelectorAll("button")
        Vector.tabulate(buttons.length)(buttons(_)).find(_.textContent == label) match
          case Some(button: HTMLElement) => button.click()
          case _                         => fail(s"no button: $label")
      click("Pause")
      assert(container.textContent.contains("Resume"), container.textContent)
      click("Resume")
      assert(container.textContent.contains("Pause"), container.textContent)
      click("Cancel")
      assert(container.textContent.contains("This job cannot be stopped"), container.textContent)
      assertEquals(controls.now(), Vector("pause", "resume", "cancel"))
    }

  test("an event page loads its encoded id, links evidence and hierarchy, and credits its picture"):
    val event = Event.Summary(
      id = Event.Id("event one"),
      label = Event.Label("<script>eruption</script>"),
      kind = Event.Kind("eruption"),
      timeSpan =
        Event.TimeSpan(notBefore = Some(Year(79L)), beginBy = None, endFrom = None, notAfter = Some(Year(79L))),
      historicity = Event.Historicity("historical"),
      placeId = Some(Place.Id("place one")),
      parentId = None,
      description = Some(Event.Description("A recorded eruption")),
      citekey = None,
      scale = Event.Scale("local"),
      scaleStated = Event.ScaleStated(literal = true),
      tier = Event.Tier("attested"),
      precision = Event.Precision("exact"),
      central = None,
      plusMinus = None,
      datingMethod = None
    )
    val picture = readFromString[CardPicture](
      """{"uid":"00000000-0000-0000-0000-000000000001","role":"image","url":"/media/one","credit":"Museum","license":"CC BY","licenseUrl":"https://example.test/license","sourceUrl":"https://example.test/picture"}"""
    )
    val detail = Event.Entry(
      event = event,
      geometry = None,
      parent = Some(event),
      children = Vector.empty,
      datings = Vector.empty,
      edges = Vector.empty,
      participants = Vector.empty,
      wikidata = None,
      media = Vector(picture),
      tier = Event.Tier("attested"),
      names = Vector.empty,
      catalogue = Vector.empty,
      sources = Vector(
        Event.SourceRef(
          Event.Citekey("source&one"),
          Some(Event.SourceRefTitle("A source")),
          None,
          Event.Via("attested"),
          Some(Event.Quote("<b>quoted</b>"))
        )
      ),
      findings = Vector.empty,
      articles = Vector(
        Event.Article(Event.ArticleSlug("article one"), Event.ArticleTitle("An article"), Event.Citekey("source&one"))
      ),
      candidates = Vector.empty,
      leads = Vector.empty,
      corrections = Vector.empty,
      creator = None,
      createdAt = None
    )
    val calls = Var(Vector.empty[Call])
    val transport = new Fetcher:
      def open(key: ApiKey): EventStream[Fetcher.Answer] = EventStream.empty
      def send(call: Call): EventStream[Fetcher.Answer] =
        calls.update(_ :+ call)
        EventStream.fromValue(Fetcher.Answer.Answered(200, writeToString(detail)))
    val reader = Entitlements.of(Vector(Permission.Name("catalogue.read")))
    mounted(ItemPage(reader, transport).event(event.id)) { container =>
      assertEquals(calls.now().map(_.path), Vector("/api/events/event%20one"))
      assertEquals(container.querySelector("h1").textContent, "<script>eruption</script>")
      assertEquals(container.querySelectorAll("script, b").length, 0)
      Vector("/place/place%20one", "/event/event%20one", "/source/source%26one", "/article/article%20one").foreach(
        path => assert(container.querySelector(s"a[href='$path']") != null, path)
      )
      assertEquals(container.querySelector("img").getAttribute("alt"), "Museum")
      assert(container.textContent.contains("CC BY"), container.textContent)
      assert(!container.textContent.contains("Sub-events"), container.textContent)
      assert(!container.textContent.contains("Unconfirmed"), container.textContent)
    }

  test("item details need their read permission before making any request"):
    val calls = Var(Vector.empty[Call])
    val transport = new Fetcher:
      def open(key: ApiKey): EventStream[Fetcher.Answer] = EventStream.empty
      def send(call: Call): EventStream[Fetcher.Answer] =
        calls.update(_ :+ call)
        EventStream.fromValue(Fetcher.Answer.Unreachable)
    val page = ItemPage(Entitlements.none, transport)
    Vector(page.place(Place.Id("a")), page.event(Event.Id("b")), page.job(JobInfo.Id("c")))
      .foreach(element => mounted(element)(container => assert(container.textContent.contains("not permitted"))))
    assertEquals(calls.now(), Vector.empty)

  test("a missing item and an unreachable server remain readable failures"):
    val held = Entitlements.of(Vector(Permission.Name("catalogue.read")))
    val missing = Fetcher.scripted(_ =>
      Fetcher.Answer.Answered(
        404,
        """{"outcome":"NotFound","problems":[{"group":"catalogue","case":"Missing","text":"No such event"}]}"""
      )
    )
    mounted(ItemPage(held, missing).event(Event.Id("missing"))) { container =>
      assert(container.textContent.contains("No such event"), container.textContent)
    }
    mounted(ItemPage(held, Fetcher.scripted(_ => Fetcher.Answer.Unreachable)).place(Place.Id("offline"))) { container =>
      assert(container.textContent.contains("does not answer"), container.textContent)
    }

  test("place cards show provenance, counts, hierarchy and text without treating data as HTML"):
    val summary = Place.Summary(
      id = Place.Id("place"),
      label = Place.Label("<script>unsafe</script>"),
      kind = Place.Kind("settlement"),
      periodStart = Some(Year(-1200L)),
      periodEnd = Some(Year(-1100L)),
      source = Some(Place.Source("catalogue")),
      names = Place.Names("Ancient name"),
      contested = Place.Contested(literal = true),
      dating = Place.Dating.Stated,
      importSource = None
    )
    val detail = Place.Detail(
      place = summary,
      geometry = None,
      parents = Vector(summary),
      children = Vector.empty,
      findings = Place.Findings(3),
      asOf = None,
      contested = Place.Contested(literal = true),
      footprints = Vector.empty,
      links = Vector.empty,
      types = Vector.empty,
      counts = Some(Place.Counts(Place.Count(2), Place.Count(3), Place.Count(1), Place.Count(4))),
      hasBoundary = Place.HasBoundary(literal = false),
      descriptions = Vector.empty,
      timeBasis = Place.TimeBasis.Dated,
      locationPrecision = Place.LocationPrecision.Stated,
      media = Vector.empty,
      siteType = None,
      record = Place.Record.empty,
      creator = None,
      createdAt = None
    )
    mounted(ItemPage.placeCard(detail)) { container =>
      assertEquals(container.querySelectorAll("script").length, 0)
      assertEquals(container.querySelector("h1").textContent, "<script>unsafe</script>")
      assert(container.textContent.contains("1200 BCE–1100 BCE"), container.textContent)
      assert(container.textContent.contains("2 sources · 3 findings · 1 articles · 4 events"), container.textContent)
      assert(container.querySelector("a[href='/place/place']") != null)
    }
