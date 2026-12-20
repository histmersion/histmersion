package com.histmersion
package web.research

import api.automation.goals.Goal
import api.automation.worklists.{QueueImported, QueueItem}
import api.kernel.operation.{Command, Permission}
import api.kernel.style.Class
import api.library.Citekey
import api.library.acquisition.Worklist
import api.library.search.Search
import api.settings.instance.UiConfig
import kernel.boundary.dom.DomValue
import web.kernel.entitlement.Entitlements
import web.kernel.request.{Call, Fetcher}
import web.kernel.route.{HashState, Router}
import web.shell.Route
import web.windows.{UiState, WindowKey}

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import com.raquo.laminar.api.L.*
import munit.FunSuite
import org.scalajs.dom.{document, window, Element, Event, HTMLElement, HTMLInputElement}

import scala.collection.mutable.ArrayBuffer
import scala.scalajs.js.undefined

final class ResearchViewSuite extends FunSuite:
  private val settings = readFromString[UiConfig]("""{
    "tiles":"/tiles", "tilesMaxZoom":14, "markerRadius":5, "viewportDebounceMs":50,
    "pageSize":2, "facetSuggestions":8, "treeDepth":4, "treeSamples":3, "maxBuckets":100,
    "debounce":{"suggestMs":20,"searchMs":20,"reloadMs":20,"previewMs":20},
    "time":{"min":-10000,"max":2100,"defaultFrom":-1400,"defaultTo":-1000},
    "narrowMaxWidthPx":600,"narrowMaxHeightPx":500,"tabletMaxWidthPx":900,
    "events":{"localFadeSeconds":10,"regionalFadeSeconds":20,"mapLimit":100,"outlineToleranceDeg":0.1},
    "mapTiles":{"maxZoom":14,"playbackBucketSeconds":1},"countersPollSeconds":30,"jobPollMs":1000,
    "keyRequired":false,"tilesTone":"readable","docsUrl":"/docs","doiResolver":"https://doi.org/",
    "mapStart":{"mode":"place","lat":0,"lon":0,"zoom":4,"label":"Start"},
    "setupDue":false,"buildId":"test"
  }""")

  private val reader = Entitlements.of(Vector(Permission.Name("research.read"), Permission.Name("library.read")))
  private val writer =
    Entitlements.of(reader.names ++ Vector(Permission.Name("research.write"), Permission.Name("library.write")))

  private def item(id: Int, status: String = "open"): QueueItem = QueueItem(
    id = summon[DomValue[QueueItem.Id]].read(id.toString).toOption.get,
    list = QueueImported.List("tasks"),
    text = QueueItem.Text("Read **Bronze** [[smith2001]] 10.1234/bronze <script>bad()</script>"),
    topic = Some(QueueItem.Topic("Bronze Age")),
    status = summon[DomValue[QueueItem.Status]].read(status).toOption.get,
    reason = None,
    createdAt = None,
    doneAt = None,
    goal = None,
    createdBy = None,
    closedBy = None,
    creator = None,
    actor = None
  )

  private def listing(items: Vector[QueueItem]): QueueItem.Listing = QueueItem.Listing(
    QueueImported.List("tasks"),
    items,
    Vector.empty,
    items.map(item =>
      QueueItem.ItemGoals(item.id, Vector(QueueItem.GoalRef(QueueItem.Goal("bronze"), QueueItem.Title("Bronze Age"))))
    )
  )

  private def mounted(
      fragment: String,
      build: (HashState[UiState], Research) => HtmlElement,
      answer: Call => Fetcher.Answer
  )(check: (Element, HashState[UiState]) => Unit): Unit =
    window.history.replaceState(undefined, "", s"/research/backlog#$fragment")
    val hash = HashState[UiState]
    val transport = Fetcher.scripted(call =>
      if call.path == "/api/config" then Fetcher.Answer.Answered(200, writeToString(settings)) else answer(call)
    )
    val links = Research(hash, Router[Route], key => hash.update(ui => ui.showing(ui.open :+ key)), transport)
    val container = document.createElement("div")
    val _ = document.body.appendChild(container)
    val root = render(container, build(hash, links))
    try check(container, hash)
    finally
      val _ = root.unmount()
      val _ = document.body.removeChild(container)

  private def rows(container: Element): Vector[Element] =
    val found = container.querySelectorAll(s".${Class.QueueRow.name}")
    Vector.tabulate(found.length)(found(_))

  private def click(container: Element, label: String): Unit =
    val buttons = container.querySelectorAll("button")
    Vector.tabulate(buttons.length)(buttons(_)).find(_.textContent == label) match
      case Some(button: HTMLElement) => button.click()
      case _                         => fail(s"no button $label in ${container.textContent}")

  private def queuePage(
      hash: HashState[UiState],
      links: Research,
      held: Entitlements,
      answer: Call => Fetcher.Answer
  ): HtmlElement =
    Lists(hash, links, Fetcher.scripted(call => answer(call)), settings, held).element(ListState.Kind.Tasks)

  test("More appends rows without replacing their DOM; readers get item links and no writes"):
    val answer: Call => Fetcher.Answer =
      _ => Fetcher.Answer.Answered(200, writeToString(listing((1 to 5).map(item(_)).toVector)))
    mounted("", (hash, links) => queuePage(hash, links, reader, answer), answer) { (container, _) =>
      val first = rows(container)
      assertEquals(first.size, 2)
      click(container, "More")
      assertEquals(rows(container).size, 4)
      assert(rows(container).take(2).zip(first).forall((after, before) => after eq before))
      assertEquals(container.querySelector("script"), null)
      assert(container.textContent.contains("<script>bad()</script>"))
      assertEquals(container.querySelector("b").textContent, "Bronze")
      assert(container.querySelector("a[href^='https://doi.org/']") != null)
      assert(container.querySelector("a[href^='/research/goals/bronze']") != null)
      assert(!container.textContent.contains("Mark done"))
      assert(!container.textContent.contains("Add item"))
    }

  test("an item link includes done rows, pages to its row, highlights it and focuses it"):
    val asked = ArrayBuffer.empty[Call]
    val answer: Call => Fetcher.Answer = call =>
      asked += call
      Fetcher.Answer.Answered(200, writeToString(listing((1 to 5).map(id => item(id, "done")).toVector)))
    mounted("item=5", (hash, links) => queuePage(hash, links, reader, answer), answer) { (container, _) =>
      assert(asked.exists(_.path.contains("all=true")))
      assertEquals(rows(container).size, 5)
      val target = container.querySelector(s".${Class.QueueTarget.name}")
      assertEquals(target.id, "queue-item-5")
      assert(document.activeElement eq target)
    }

  test("show done and list search live in the hash; typing a list filter does not refetch"):
    val asked = ArrayBuffer.empty[Call]
    val answer: Call => Fetcher.Answer = call =>
      asked += call
      Fetcher.Answer.Answered(200, writeToString(listing(Vector(item(1)))))
    mounted("", (hash, links) => queuePage(hash, links, reader, answer), answer) { (container, hash) =>
      container.querySelector("input[type=checkbox]") match
        case box: HTMLInputElement =>
          box.checked = true
          val _ = box.dispatchEvent(new Event("change"))
        case _ => fail("no show done box")
      assert(hash.now().lists.done.contains(ListState.Kind.Tasks))
      val before = asked.size
      container.querySelector("input[type=search]") match
        case field: HTMLInputElement =>
          field.value = "nothing matches"
          val _ = field.dispatchEvent(new Event("input"))
        case _ => fail("no search box")
      assertEquals(rows(container).size, 0)
      assertEquals(asked.size, before)
      assert(window.location.hash.contains("listQ=nothing%20matches"))
    }

  test("a successful write refreshes an existing keyed row and sends the patch operation"):
    val asked = ArrayBuffer.empty[Call]
    var changed = false
    val answer: Call => Fetcher.Answer = call =>
      asked += call
      if call.method == Command.Method.Patch then
        changed = true
        Fetcher.Answer.Answered(200, writeToString(item(1, "done")))
      else Fetcher.Answer.Answered(200, writeToString(listing(Vector(item(1, if changed then "done" else "open")))))
    mounted("tasksDone=1", (hash, links) => queuePage(hash, links, writer, answer), answer) { (container, _) =>
      click(container, "Mark done")
      assert(container.textContent.contains("Reopen"))
      assert(
        asked.exists(call =>
          call.method == Command.Method.Patch && call.path == "/api/queue/items/1" &&
            call.body.exists(_.contains("\"status\":\"done\""))
        )
      )
    }

  test("a missing read permission makes no list request; an unreachable list names the failure"):
    val asked = ArrayBuffer.empty[Call]
    val answer: Call => Fetcher.Answer = call => { asked += call; Fetcher.Answer.Unreachable }
    mounted("", (hash, links) => queuePage(hash, links, Entitlements.none, answer), answer) { (container, _) =>
      assertEquals(asked.size, 0)
      assert(container.textContent.contains("not permitted"))
    }
    mounted("", (hash, links) => queuePage(hash, links, reader, answer), answer) { (container, _) =>
      assert(container.textContent.contains("The server does not answer"))
    }

  test("goals follow every configured server page before forming their stable tree"):
    val asked = ArrayBuffer.empty[Call]
    val goal = readFromString[Goal]("""{"slug":"bronze","title":"Bronze Age","status":"planned",
      "notes":null,"tags":[],"regions":[],"periodStart":null,"periodEnd":null,"parentSlug":null,
      "updatedAt":"2026-12-20T00:00:00Z","createdAt":"2026-12-20T00:00:00Z",
      "creator":{"kind":"manual","surface":"web","plugin":null,"workflow":null,"agent":null,"job":null}}""")
    val answer: Call => Fetcher.Answer = call =>
      asked += call
      val body = if call.path == "/api/config" then writeToString(settings)
      else if call.path.contains("offset=2") then
        writeToString(Goal.List(Goal.Count(1), Vector(goal), Goal.Count(2), None))
      else writeToString(Goal.List(Goal.Count(1), Vector.empty, Goal.Count(0), Some(Goal.Count(2))))
      Fetcher.Answer.Answered(200, body)
    mounted("", (_, links) => links.goals(reader), answer) { (container, _) =>
      assert(container.textContent.contains("Bronze Age"))
      assert(asked.exists(_.path.contains("limit=2")))
      assert(asked.exists(_.path.contains("offset=2")))
      assert(!container.textContent.contains("Create goal"))
    }

  test("acquisition reads use their own operation and keep stored checks and goal links"):
    val acquired = Worklist(
      Worklist.Id(7),
      Worklist.Name("acquire"),
      Worklist.Text("A wanted source"),
      None,
      Worklist.Status("open"),
      None,
      None,
      None,
      None,
      None,
      None,
      None,
      None
    )
    val check = Worklist.Check(
      Worklist.Id(7),
      summon[DomValue[Worklist.At]].read("2026-12-20T00:00:00Z").toOption.get,
      Worklist.Status("no-copy"),
      Worklist.Reason("No legal copy found"),
      Worklist.Tries(2)
    )
    val answer: Call => Fetcher.Answer = call =>
      assert(call.path.startsWith("/api/queue/acquire"))
      Fetcher.Answer.Answered(
        200,
        writeToString(
          Worklist.Listed(
            Worklist.Name("acquire"),
            Vector(acquired),
            Vector(check),
            Vector(
              Worklist.GoalRef(
                Worklist.Id(7),
                Vector(Worklist.GoalName(Worklist.Goal("bronze"), Worklist.Label("Bronze Age")))
              )
            )
          )
        )
      )
    mounted(
      "",
      (hash, links) =>
        Lists(hash, links, Fetcher.scripted(call => answer(call)), settings, reader)
          .element(ListState.Kind.Acquire),
      answer
    ) { (container, _) =>
      assert(container.textContent.contains("No legal copy found"))
      assert(container.textContent.contains("2 checks"))
      assert(container.querySelector("a[href^='/research/goals/bronze']") != null)
    }

  test("a goal page links its sources, queries and queue items through the same address state"):
    val view = readFromString[Goal.View]("""{
      "goal":{"slug":"bronze","title":"Bronze Age","status":"seeding","notes":"A question",
        "tags":["bronze"],"regions":[],"periodStart":-1300,"periodEnd":-1100,"parentSlug":null,
        "updatedAt":"2026-12-20T00:00:00Z","createdAt":"2026-12-20T00:00:00Z",
        "creator":{"kind":"manual","surface":"web","plugin":null,"workflow":null,"agent":null,"job":null}},
      "children":[],"plan":null,"budgetUsd":0.125,
      "links":[
        {"kind":"source","ref":"smith2001","title":"A source","note":null,"createdAt":"2026-12-20T00:00:00Z","queue":null},
        {"kind":"query","ref":"bronze & iron","title":null,"note":null,"createdAt":"2026-12-20T00:00:00Z","queue":null},
        {"kind":"queue-item","ref":"5","title":"An item","note":"Read it","createdAt":"2026-12-20T00:00:00Z","queue":"tasks"}
      ]
    }""")
    val answer: Call => Fetcher.Answer = call =>
      assertEquals(call.path, "/api/goals/bronze/view")
      Fetcher.Answer.Answered(200, writeToString(view))
    mounted("", (_, links) => links.goal(Goal.Slug("bronze"), reader), answer) { (container, hash) =>
      assert(container.textContent.contains("A question"))
      assert(container.textContent.contains("0.125 USD"))
      assert(!container.textContent.contains("Add link"))
      def follow(label: String): Unit =
        val anchors = container.querySelectorAll("a")
        Vector.tabulate(anchors.length)(anchors(_)).find(_.textContent == label) match
          case Some(anchor: HTMLElement) => anchor.click()
          case _                         => fail(s"no link $label")
      follow("A source")
      assert(hash.now().open.contains(WindowKey.Source(Citekey("smith2001"))))
      follow("bronze & iron")
      assertEquals(hash.now().filter.words, Some(Search.Words("bronze & iron")))
      assertEquals(window.location.pathname, "/explore")
      follow("#5 An item")
      assertEquals(hash.now().lists.target, Some(QueueItem.Id(5)))
      assertEquals(window.location.pathname, "/research/backlog")
      assert(hash.now().open.contains(WindowKey.Source(Citekey("smith2001"))))
    }

  test("a malformed goal response is visible instead of rendering an empty page"):
    val answer: Call => Fetcher.Answer = _ => Fetcher.Answer.Answered(200, "not-json")
    mounted("", (_, links) => links.goal(Goal.Slug("missing"), reader), answer) { (container, _) =>
      assert(container.textContent.contains("The server's answer could not be read"))
    }
