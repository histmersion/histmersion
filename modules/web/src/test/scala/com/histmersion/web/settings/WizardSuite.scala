package com.histmersion
package web.settings

import api.jobs.JobInfo
import api.kernel.ApiKey
import api.kernel.operation.{Command, Permission}
import api.samples.settings.SettingsSamples
import api.settings.{Field, Page, Write, Written}
import api.settings.instance.UiConfig
import web.kernel.entitlement.Entitlements
import web.kernel.request.{Call, Fetcher}
import web.setup.Wizard

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import com.raquo.laminar.api.L.{render, EventBus, EventStream, Signal}
import hearth.kindlings.optics.syntax.*
import munit.FunSuite
import org.scalajs.dom.{document, Element, HTMLButtonElement, HTMLInputElement}

import scala.collection.mutable.ArrayBuffer

final class WizardSuite extends FunSuite:
  private val held = Entitlements.of(
    Vector(
      Permission.Name("settings.read"),
      Permission.Name("settings.write"),
      Permission.Name("instance.read"),
      Permission.Name("catalogue.read"),
      Permission.Name("catalogue.write")
    )
  )
  private val completed = Field(
    Field.Key("histmersion.setup.completed"),
    Field.Section("setup"),
    Field.Kind.Flag,
    Field.Doc("Completed"),
    default = Some(Field.Value("false")),
    value = None,
    effective = Some(Field.Value("false")),
    Field.Source.Default,
    None,
    None,
    None,
    None,
    resolved = None
  )
  private val page = Page(
    None,
    Page.Exists(literal = false),
    Page.Version("scratch-version"),
    Vector(Page.Section(completed.section, completed.doc, Vector(completed))),
    Vector.empty,
    Page.Restartable(literal = false),
    Page.SetupDue(literal = true)
  )
  private val saved = SettingsSamples.written
    .modify(_.changed)
    .setTo(Vector(completed.key))
    .modify(_.version)
    .setTo(Page.Version("saved-version"))
    .modify(_.created)
    .setTo(Written.Created(literal = true))
  private val job = JobInfo(
    JobInfo.Id("test-download"),
    JobInfo.Kind.Init,
    JobInfo.Status.Done,
    None,
    None,
    None,
    None,
    JobInfo.CreatedAt("test"),
    JobInfo.UpdatedAt("test"),
    None,
    None
  )
  private lazy val config = readFromString[UiConfig]("""{
    "tiles":"/tiles","tilesMaxZoom":14,"markerRadius":5,"viewportDebounceMs":100,
    "pageSize":30,"facetSuggestions":10,"placeSearchLetters":3,"treeDepth":3,"treeSamples":3,"maxBuckets":400,
    "debounce":{"suggestMs":100,"searchMs":100,"reloadMs":100,"previewMs":100},
    "time":{"min":-10000,"max":2026,"defaultFrom":-3000,"defaultTo":2026},
    "published":{"min":1850,"max":2026},
    "narrowMaxWidthPx":600,"narrowMaxHeightPx":500,"tabletMaxWidthPx":900,
    "events":{"localFadeSeconds":1,"regionalFadeSeconds":1,"mapLimit":100,"outlineToleranceDeg":1},
    "mapTiles":{"maxZoom":14,"playbackBucketSeconds":1},"countersPollSeconds":30,"jobPollMs":60000,
    "keyRequired":false,"tilesTone":"readable","tilesMuted":"/tiles-muted","docsUrl":"/docs","doiResolver":"https://doi.org/",
    "mapStart":{"mode":"world","lat":0,"lon":0,"zoom":2,"label":"World"},
    "setupDue":true,"buildId":"test","baseMapSource":"online","mapLanguage":"en","agentsEnabled":false
  }""")

  private def mounted(transport: Fetcher)(run: Element => Unit): Unit =
    val container = document.createElement("div")
    val _ = document.body.appendChild(container)
    val root =
      render(container, Wizard(transport, Downloads(transport), _ => (), Signal.fromValue(None)).element(held, config))
    try run(container)
    finally
      val _ = root.unmount()
      val _ = document.body.removeChild(container)

  private def button(container: Element, text: String): HTMLButtonElement =
    val listed = container.querySelectorAll("button")
    Vector
      .tabulate(listed.length)(listed(_))
      .collectFirst {
        case found: HTMLButtonElement if found.textContent == text => found
      }
      .getOrElse(fail(s"no button '$text'"))

  private def bundled(container: Element): HTMLInputElement =
    val labels = container.querySelectorAll("label")
    val label = Vector
      .tabulate(labels.length)(labels(_))
      .find(_.textContent.contains("Historical boundaries, regions and named periods"))
      .getOrElse(fail("no bundled data choice"))
    label.querySelector("input") match
      case check: HTMLInputElement => check
      case _                       => fail("no checkbox")

  private def chooseBundled(container: Element): Unit =
    val check = bundled(container)
    if !check.checked then check.click()

  private def answer(call: Call): Fetcher.Answer =
    val body = call.path match
      case "/api/settings" if call.method == Command.Method.Get => writeToString(page)
      case "/api/settings"                                      => writeToString(saved)
      case "/api/init?fetch=true"                               => writeToString(job)
      case "/api/jobs/test-download"                            => writeToString(job)
      case _                                                    => "[]"
    Fetcher.Answer.Answered(200, body)

  test("skip saves completion and starts no download"):
    val calls = ArrayBuffer.empty[Call]
    val transport = Fetcher.scripted { call => calls += call; answer(call) }
    mounted(transport) { container =>
      button(container, "Skip the rest, use the defaults").click()
      val posts = calls.filter(_.method == Command.Method.Post).toVector
      assertEquals(posts.map(_.path), Vector("/api/settings"))
      val write = readFromString[Write](posts.head.body.getOrElse(fail("no body")))
      assertEquals(write.changes.map(_.key), Vector(completed.key))
      assert(container.textContent.contains("Saved"))
      assert(container.textContent.contains("Open the map"))
    }

  test("recommendations start selected and backtracking preserves a deselection"):
    mounted(Fetcher.scripted(answer)) { container =>
      Vector.fill(3)(()).foreach(_ => button(container, "Continue").click())
      assert(bundled(container).checked)
      bundled(container).click()
      button(container, "Continue").click()
      button(container, "Back").click()
      assert(!bundled(container).checked)
    }

  test("choosing downloads never writes before finishing, and a failed save starts none"):
    val calls = ArrayBuffer.empty[Call]
    val transport = Fetcher.scripted { call =>
      calls += call
      if call.method == Command.Method.Post then Fetcher.Answer.Unreachable else answer(call)
    }
    mounted(transport) { container =>
      Vector.fill(3)(()).foreach(_ => button(container, "Continue").click())
      chooseBundled(container)
      assert(calls.forall(_.method == Command.Method.Get))
      Vector.fill(3)(()).foreach(_ => button(container, "Continue").click())
      button(container, "Finish and start the downloads").click()
      assertEquals(calls.filter(_.method == Command.Method.Post).map(_.path).toVector, Vector("/api/settings"))
      assert(container.textContent.contains("server does not answer"))
      assert(!container.textContent.contains("Open the map"))
    }

  test("selected downloads start only after the save answer and are followed as jobs"):
    val calls = ArrayBuffer.empty[Call]
    val savedAnswer = new EventBus[Fetcher.Answer]
    val transport = new Fetcher:
      def send(call: Call): EventStream[Fetcher.Answer] =
        calls += call
        if call.path == "/api/settings" && call.method == Command.Method.Post then savedAnswer.events.take(1)
        else EventStream.fromValue(answer(call))
      def open(key: ApiKey): EventStream[Fetcher.Answer] = EventStream.empty
    mounted(transport) { container =>
      Vector.fill(3)(()).foreach(_ => button(container, "Continue").click())
      chooseBundled(container)
      Vector.fill(3)(()).foreach(_ => button(container, "Continue").click())
      button(container, "Finish and start the downloads").click()
      assertEquals(calls.filter(_.method == Command.Method.Post).map(_.path).toVector, Vector("/api/settings"))
      savedAnswer.emit(Fetcher.Answer.Answered(200, writeToString(saved)))
      val posted = calls.filter(_.method == Command.Method.Post).map(_.path).toVector
      assertEquals(posted.head, "/api/settings")
      assert(posted.contains("/api/init?fetch=true"), posted.toString)
      assert(calls.exists(_.path == "/api/jobs/test-download"))
      assert(container.textContent.contains("test-download"))
    }
