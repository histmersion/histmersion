package com.histmersion
package web.items

import api.catalogue.places.Place
import api.jobs.JobInfo
import api.kernel.operation.Permission
import api.kernel.time.Year
import web.activity.ActivitySuite
import web.kernel.entitlement.Entitlements
import web.kernel.request.{Call, Fetcher}

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import com.raquo.laminar.api.L.*
import munit.FunSuite
import org.scalajs.dom.{document, Element}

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
    var calls = Vector.empty[Call]
    val ticks = new EventBus[Unit]
    val transport = Fetcher.scripted { call =>
      calls = calls :+ call
      Fetcher.Answer.Answered(
        200,
        if call.segments == Vector("api", "config") then writeToString(ActivitySuite.config)
        else writeToString(job(JobInfo.Status.Running))
      )
    }
    val reader = Entitlements.of(Vector(Permission.Name("instance.read")))
    mounted(ItemPage(reader, transport, _ => ticks.events).job(JobInfo.Id("job one"))) { container =>
      assert(container.textContent.contains("Imported reference data"), container.textContent)
      assertEquals(container.querySelector("a[href^='/source/']").getAttribute("href"), "/source/source%26one")
      assert(calls.exists(_.path == "/api/jobs/job%20one"))
      assertEquals(container.querySelectorAll("button").length, 0)
      val before = calls.size
      ticks.emit(())
      assertEquals(calls.size, before + 1)
    }
    val stopped = calls.size
    ticks.emit(())
    assertEquals(calls.size, stopped)

  test("terminal and unknown states have no controls; running, paused and queued states offer only their actions"):
    assertEquals(ItemPage.actions(JobInfo.Status.Running), Vector(ItemPage.Action.Pause, ItemPage.Action.Cancel))
    assertEquals(ItemPage.actions(JobInfo.Status.Paused), Vector(ItemPage.Action.Resume, ItemPage.Action.Cancel))
    assertEquals(ItemPage.actions(JobInfo.Status.Queued), Vector(ItemPage.Action.Cancel))
    Vector(JobInfo.Status.Done, JobInfo.Status.Failed, JobInfo.Status.Cancelled, JobInfo.Status("future")).foreach(
      status => assertEquals(ItemPage.actions(status), Vector.empty)
    )

  test("item details need their read permission before making any request"):
    var calls = Vector.empty[Call]
    val transport = Fetcher.scripted { call => calls = calls :+ call; Fetcher.Answer.Unreachable }
    val page = ItemPage(Entitlements.none, transport)
    Vector(page.place(Place.Id("a")), page.event(api.catalogue.events.Event.Id("b")), page.job(JobInfo.Id("c")))
      .foreach(element => mounted(element)(container => assert(container.textContent.contains("not permitted"))))
    assertEquals(calls, Vector.empty)

  test("a missing item and an unreachable server remain readable failures"):
    val held = Entitlements.of(Vector(Permission.Name("catalogue.read")))
    val missing = Fetcher.scripted(_ =>
      Fetcher.Answer.Answered(
        404,
        """{"outcome":"NotFound","problems":[{"group":"catalogue","case":"Missing","text":"No such event"}]}"""
      )
    )
    mounted(ItemPage(held, missing).event(api.catalogue.events.Event.Id("missing"))) { container =>
      assert(container.textContent.contains("No such event"), container.textContent)
    }
    mounted(ItemPage(held, Fetcher.scripted(_ => Fetcher.Answer.Unreachable)).place(Place.Id("offline"))) { container =>
      assert(container.textContent.contains("does not answer"), container.textContent)
    }

  test("place cards show provenance, counts, hierarchy and text without treating data as HTML"):
    val summary = Place.Summary(
      Place.Id("place"),
      Place.Label("<script>unsafe</script>"),
      Place.Kind("settlement"),
      Some(Year(-1200L)),
      Some(Year(-1100L)),
      Some(Place.Source("catalogue")),
      Place.Names("Ancient name"),
      Place.Contested(literal = true),
      Place.Dating.Stated,
      None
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
