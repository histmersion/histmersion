package com.histmersion
package web.research

import api.automation.agents.RunInfo
import api.automation.goals.Goal
import api.automation.managers.ManagerInfo
import api.automation.worklists.{QueueImported, QueueItem}
import api.kernel.operation.{Command, Permission}
import api.kernel.style.Class
import api.library.Citekey
import api.library.acquisition.Worklist
import api.library.search.Search
import api.samples.automation.AutomationSamples
import api.settings.instance.UiConfig
import kernel.boundary.dom.DomValue
import web.activity.Activity
import web.kernel.entitlement.Entitlements
import web.kernel.request.{Call, Fetcher}
import web.kernel.route.{HashState, Router}
import web.shell.Route
import web.windows.{UiState, WindowKey}

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import com.raquo.laminar.api.L.*
import hearth.kindlings.optics.syntax.*
import munit.FunSuite
import org.scalajs.dom.{document, window, Element, Event, HTMLElement, HTMLInputElement, HTMLTextAreaElement}

import java.time.{Clock, Instant, ZoneOffset}

import scala.collection.mutable.ArrayBuffer
import scala.scalajs.js.undefined

final class ResearchViewSuite extends FunSuite:
  private lazy val settings = readFromString[UiConfig]("""{
    "tiles":"/tiles", "tilesMaxZoom":14, "markerRadius":5, "viewportDebounceMs":50,
    "pageSize":2, "facetSuggestions":8, "placeSearchLetters":3, "treeDepth":4, "treeSamples":3, "maxBuckets":100,
    "debounce":{"suggestMs":20,"searchMs":20,"reloadMs":20,"previewMs":20},
    "time":{"min":-10000,"max":2100,"defaultFrom":-1400,"defaultTo":-1000},
    "published":{"min":1850,"max":2026},
    "narrowMaxWidthPx":600,"narrowMaxHeightPx":500,"tabletMaxWidthPx":900,
    "events":{"localFadeSeconds":10,"regionalFadeSeconds":20,"mapLimit":100,"outlineToleranceDeg":0.1},
    "mapTiles":{"maxZoom":14,"playbackBucketSeconds":1},"countersPollSeconds":30,"jobPollMs":1000,
    "keyRequired":false,"tilesTone":"readable","tilesMuted":"/tiles-muted","docsUrl":"/docs","doiResolver":"https://resolver.example/doi/",
    "mapStart":{"mode":"place","lat":0,"lon":0,"zoom":4,"label":"Start"},
    "setupDue":false,"buildId":"test","baseMapSource":"online","mapLanguage":"en","agentsEnabled":false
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

  private def listing(items: Vector[QueueItem], older: Option[QueueItem.Id] = None): QueueItem.Listing =
    QueueItem.Listing(
      QueueImported.List("tasks"),
      items,
      Vector.empty,
      items.map(item =>
        QueueItem.ItemGoals(item.id, Vector(QueueItem.GoalRef(QueueItem.Goal("bronze"), QueueItem.Title("Bronze Age"))))
      ),
      older
    )

  private def mounted(
      fragment: String,
      build: (HashState[UiState], Research) => HtmlElement,
      answer: Call -> Fetcher.Answer
  )(check: (Element, HashState[UiState]) => Unit): Unit =
    window.history.replaceState(undefined, "", s"/research/backlog#$fragment")
    val hash = HashState[UiState]
    val transport = Fetcher.scripted(call =>
      if call.path == "/api/config" then Fetcher.Answer.Answered(200, writeToString(settings)) else answer(call)
    )
    val links = Research(
      hash,
      Router[Route],
      key => hash.update(ui => ui.showing(ui.open :+ key)),
      transport,
      Clock.fixed(Instant.parse("2026-12-28T12:00:00Z"), ZoneOffset.UTC)
    )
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

  private def buttonLabels(container: Element): Vector[String] =
    val buttons = container.querySelectorAll("button")
    Vector.tabulate(buttons.length)(buttons(_).textContent)

  private def tick(container: Element, label: String): Unit =
    container.querySelector(s"input[aria-label='$label']") match
      case box: HTMLInputElement => box.click()
      case _                     => fail(s"no tick box $label")

  private def write(container: Element, label: String, text: String): Unit =
    container.querySelector(s"textarea[aria-label='$label']") match
      case area: HTMLTextAreaElement =>
        area.value = text
        val _ = area.dispatchEvent(new Event("input"))
      case _ => fail(s"no text area $label")

  private def enter(container: Element, label: String, text: String): Unit =
    container.querySelector(s"input[aria-label='$label']") match
      case field: HTMLInputElement =>
        field.value = text
        val _ = field.dispatchEvent(new Event("input"))
      case _ => fail(s"no field $label")

  private def queuePage(
      hash: HashState[UiState],
      links: Research,
      held: Entitlements,
      answer: Call -> Fetcher.Answer
  ): HtmlElement =
    Lists(hash, links, Fetcher.scripted(call => answer(call)), settings, held).element(ListState.Kind.Tasks)

  test("More appends rows without replacing their DOM; readers get item links and no writes"):
    val answer: Call -> Fetcher.Answer =
      _ => Fetcher.Answer.Answered(200, writeToString(listing((1 to 5).map(item(_)).toVector)))
    mounted("", (hash, links) => queuePage(hash, links, reader, answer), answer) { (container, _) =>
      val first = rows(container)
      assertEquals(first.size, 2)
      click(container, "More")
      assertEquals(rows(container).size, 4)
      assert(rows(container).take(2).zip(first).forall((after, before) => after eq before))
      assert(container.querySelector("script") == null)
      assert(container.textContent.contains("<script>bad()</script>"))
      assertEquals(container.querySelector("b").textContent, "Bronze")
      assertEquals(
        container.querySelector("a[href^='https://resolver.example/doi/']").getAttribute("href"),
        "https://resolver.example/doi/10.1234/bronze"
      )
      assert(container.querySelector("a[href^='/research/goals/bronze']") != null)
      assert(!container.textContent.contains("Mark done"))
      assert(!container.textContent.contains("Add item"))
    }

  test("an item link includes done rows, pages to its row, highlights it and focuses it"):
    val asked = ArrayBuffer.empty[Call]
    val answer: Call -> Fetcher.Answer = call =>
      asked += call
      Fetcher.Answer.Answered(200, writeToString(listing((1 to 5).map(id => item(id, "done")).toVector)))
    mounted("listItem=5", (hash, links) => queuePage(hash, links, reader, answer), answer) { (container, _) =>
      assert(asked.exists(_.path.contains("all=true")))
      assertEquals(rows(container).size, 5)
      val target = container.querySelector(s".${Class.QueueTarget.name}")
      assertEquals(target.id, "queue-item-5")
      assert(document.activeElement eq target)
    }

  test("show done and list search live in the hash; typing a list filter does not refetch"):
    val asked = ArrayBuffer.empty[Call]
    val answer: Call -> Fetcher.Answer = call =>
      asked += call
      Fetcher.Answer.Answered(200, writeToString(listing(Vector(item(1)))))
    mounted("", (hash, links) => queuePage(hash, links, reader, answer), answer) { (container, hash) =>
      click(container, "show done")
      assert(hash.now().lists.done.contains(ListState.Kind.Tasks))
      val before = asked.size
      hash.update(_.listing(_.searching(ListState.Query.read("nothing matches"))))
      assertEquals(rows(container).size, 0)
      assertEquals(asked.size, before)
      assertEquals(container.querySelectorAll("input[aria-label='Filter list']").length, 0)
      assert(container.querySelector(".btn-toggle svg, button svg") != null)
    }

  test("a list narrowed to a goal says so, and 'show every item' widens it again"):
    val answer: Call -> Fetcher.Answer = _ => Fetcher.Answer.Answered(200, writeToString(listing(Vector(item(1)))))
    mounted("listGoal=bronze", (hash, links) => queuePage(hash, links, reader, answer), answer) { (container, hash) =>
      assert(container.textContent.contains("Only the items of the goal Bronze"), container.textContent)
      val anchors = container.querySelectorAll("a")
      Vector.tabulate(anchors.length)(anchors(_)).find(_.textContent == "show every item") match
        case Some(anchor: HTMLElement) => anchor.click()
        case _                         => fail("no 'show every item'")
      assertEquals(hash.now().lists.goal, None)
    }

  test("a successful write refreshes an existing keyed row and sends the patch operation"):
    val asked = ArrayBuffer.empty[Call]
    val answer: Call -> Fetcher.Answer = call =>
      asked += call
      if call.method == Command.Method.Patch then Fetcher.Answer.Answered(200, writeToString(item(1, "done")))
      else
        val status = if asked.exists(_.method == Command.Method.Patch) then "done" else "open"
        Fetcher.Answer.Answered(200, writeToString(listing(Vector(item(1, status)))))
    mounted("tasksDone=1", (hash, links) => queuePage(hash, links, writer, answer), answer) { (container, _) =>
      tick(container, "Mark done")
      assert(container.querySelector("input[aria-label='Reopen']") != null)
      assert(
        asked.exists(call =>
          call.method == Command.Method.Patch && call.path == "/api/queue/items/1" &&
            call.body.exists(_.contains("\"status\":\"done\""))
        )
      )
    }

  test("a missing read permission makes no list request; an unreachable list names the failure"):
    val asked = ArrayBuffer.empty[Call]
    val answer: Call -> Fetcher.Answer = call => { asked += call; Fetcher.Answer.Unreachable }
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
    val answer: Call -> Fetcher.Answer = call =>
      asked += call
      val body = if call.path == "/api/config" then writeToString(settings)
      else if call.path.contains("offset=2") then
        writeToString(Goal.List(Goal.Count(1), Vector(goal), Goal.Count(2), None))
      else writeToString(Goal.List(Goal.Count(1), Vector.empty, Goal.Count(0), Some(Goal.Count(2))))
      Fetcher.Answer.Answered(200, body)
    mounted("", (_, links) => links.goals(reader), answer) { (container, _) =>
      assert(
        container.textContent.contains("Bronze Age"),
        s"${container.textContent}; ${asked.map(_.path).mkString(", ")}"
      )
      assert(asked.exists(_.path.contains("limit=2")))
      assert(asked.exists(_.path.contains("offset=2")))
      assert(!container.textContent.contains("Create goal"))
    }

  test("a writer creates a research area: the slug follows the title, and plan, seed, watch and its ingest go along"):
    val goal = readFromString[Goal]("""{"slug":"the-bronze-age","title":"The Bronze Age","status":"planned",
      "notes":null,"tags":[],"regions":[],"periodStart":null,"periodEnd":null,"parentSlug":null,
      "updatedAt":"2026-12-20T00:00:00Z","createdAt":"2026-12-20T00:00:00Z",
      "creator":{"kind":"manual","surface":"web","plugin":null,"workflow":null,"agent":null,"job":null}}""")
    val created = ManagerInfo.AreaCreated(goal, run = Some(AutomationSamples.runId), seed = None, watch = None)
    val asked = ArrayBuffer.empty[Call]
    val answer: Call -> Fetcher.Answer = call =>
      asked += call
      val body = if call.path == "/api/config" then writeToString(settings)
      else if call.path == "/api/goals/areas" then writeToString(created)
      else writeToString(Goal.List(Goal.Count(0), Vector.empty, Goal.Count(0), None))
      Fetcher.Answer.Answered(200, body)
    mounted("", (_, links) => links.goals(writer), answer) { (container, hash) =>
      enter(container, label = "title", text = "The Bronze Age")
      container.querySelector("input[aria-label='slug']") match
        case field: HTMLInputElement => assertEquals(field.value, "the-bronze-age")
        case _                       => fail("no slug field")
      enter(container, label = "tags", text = "bronze, metal, bronze")
      val boxes = container.querySelectorAll(".goal-on input")
      boxes(2) match
        case watch: HTMLElement => watch.click()
        case _                  => fail("no watch box")
      container.querySelectorAll(".goal-on input")(3) match
        case ingest: HTMLElement => ingest.click()
        case _                   => fail("no ingest box")
      enter(container, label = "ingests a day at most", text = "3")
      click(container, "create")
      val sent =
        asked.filter(_.path == "/api/goals/areas").flatMap(_.body).map(readFromString[ManagerInfo.Area](_)).toVector
      assertEquals(sent.map(_.slug), Vector(Goal.Slug("the-bronze-age")))
      assertEquals(sent.flatMap(_.goal.tags).flatten, Vector(Goal.Tag("bronze"), Goal.Tag("metal")))
      assertEquals(sent.flatMap(_.plan), Vector(ManagerInfo.Flag(literal = true)))
      assertEquals(
        sent.flatMap(_.watch).flatten,
        Vector(ManagerInfo.Spec("autoIngest=true"), ManagerInfo.Spec("autoIngestPerDay=3"))
      )
      assert(container.textContent.contains("research area the-bronze-age created; the planner is running"))
      assert(hash.now().open.contains(WindowKey.GoalPage(Goal.Slug("the-bronze-age"))), hash.now().open)
    }

  test("the new area form keeps a slug a person typed, and needs a title"):
    val form = Research.AreaForm.empty.titled("Iron Age!")
    assertEquals(form.shownSlug, "iron-age")
    assertEquals(form.slugged("iron").shownSlug, "iron")
    assertEquals(form.slugged("iron").slugged("").shownSlug, "iron-age")
    assertEquals(Research.AreaForm.area(Research.AreaForm.empty), None)
    assertEquals(Research.AreaForm.watched(form), None)
    assertEquals(
      Research.AreaForm.watched(form.watching(on = true)),
      Some(Vector(ManagerInfo.Spec("autoIngest=false")))
    )

  test("acquisition reads use their own operation and keep stored checks and goal links"):
    val acquired = Worklist(
      Worklist.Id(7),
      Worklist.Name("acquire"),
      Worklist.Text("A wanted source"),
      None,
      Worklist.Status("open"),
      None,
      createdAt = None,
      doneAt = None,
      None,
      createdBy = None,
      closedBy = None,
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
    val answer: Call -> Fetcher.Answer = call =>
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
            ),
            None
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
      assert(container.querySelector("[title='checked 2 time(s)']") != null)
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
    val answer: Call -> Fetcher.Answer = call =>
      if call.path == "/api/goals/bronze/view" then Fetcher.Answer.Answered(200, writeToString(view))
      else if call.path.startsWith("/api/queue") then Fetcher.Answer.Answered(200, writeToString(listing(Vector.empty)))
      else Fetcher.Answer.Answered(200, writeToString(ManagerInfo.List(Vector.empty)))
    mounted("open=goals&tasksDone=1", (_, links) => links.goal(Goal.Slug("bronze"), reader), answer) {
      (container, hash) =>
        assert(container.textContent.contains("A question"))
        assert(container.textContent.contains("0.125 USD"))
        assert(!container.textContent.contains("Add link"))
        val query = container.querySelector("a[href^='/explore#'][href*='q=']").getAttribute("href")
        val mapped = container.querySelector("a[href^='/explore#'][href*='goal=']").getAttribute("href")
        assert(mapped.contains("goal=bronze"), mapped)
        assert(mapped.contains("open=goals"), mapped)
        assert(query.contains("q=bronze%20%26%20iron"))
        assert(query.contains("open=goals"))
        assert(query.contains("tasksDone=1"))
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

  test("a writer plans a goal: the planner run starts for it and its window opens; a reader has no button"):
    val view = readFromString[Goal.View]("""{
      "goal":{"slug":"bronze","title":"Bronze Age","status":"planned","notes":null,
        "tags":[],"regions":[],"periodStart":null,"periodEnd":null,"parentSlug":null,
        "updatedAt":"2026-12-20T00:00:00Z","createdAt":"2026-12-20T00:00:00Z",
        "creator":{"kind":"manual","surface":"web","plugin":null,"workflow":null,"agent":null,"job":null}},
      "children":[],"plan":null,"budgetUsd":null,"links":[]
    }""")
    val started = Var(Vector.empty[Call])
    val answer: Call -> Fetcher.Answer = call =>
      if call.path == "/api/goals/bronze/view" then Fetcher.Answer.Answered(200, writeToString(view))
      else if call.body.isDefined && call.path == "/api/agents/runs" then
        started.update(_ :+ call)
        Fetcher.Answer.Answered(200, writeToString(AutomationSamples.run))
      else if call.path.startsWith("/api/queue") then Fetcher.Answer.Answered(200, writeToString(listing(Vector.empty)))
      else Fetcher.Answer.Answered(200, writeToString(ManagerInfo.List(Vector.empty)))
    mounted("", (_, links) => links.goal(Goal.Slug("bronze"), writer), answer) { (container, hash) =>
      val buttons = container.querySelectorAll("button")
      Vector.tabulate(buttons.length)(buttons(_)).find(_.textContent == "Plan this goal") match
        case Some(button: HTMLElement) => button.click()
        case _                         => fail("no Plan this goal")
      assertEquals(started.now().size, 1)
      val asked = started.now().head.body.map(readFromString[RunInfo.Start](_))
      assertEquals(asked.map(_.pipeline), Some(RunInfo.Pipeline("plan-goal")))
      assertEquals(asked.flatMap(_.goal), Some(RunInfo.Goal("bronze")))
      assert(hash.now().open.contains(WindowKey.Run(AutomationSamples.runId)), hash.now().open)
      assert(container.textContent.contains("The planner is running"), container.textContent)
    }
    mounted("", (_, links) => links.goal(Goal.Slug("bronze"), reader), answer) { (container, _) =>
      assert(!container.textContent.contains("Plan this goal"))
    }
    val waiting: Call -> Fetcher.Answer = call =>
      if call.segments == Vector("api", "agents", "approvals") then
        assert(call.query.contains("kind" -> "goal-plan"), call.query)
        assert(call.query.contains("subject" -> "bronze"), call.query)
        Fetcher.Answer.Answered(200, writeToString(AutomationSamples.approvals))
      else answer(call)
    mounted("", (_, links) => links.goal(Goal.Slug("bronze"), writer), waiting) { (container, _) =>
      assert(container.textContent.contains("A plan waits for your decision"), container.textContent)
      assert(!container.textContent.contains("Plan this goal"))
    }

  test("a malformed goal response is visible instead of rendering an empty page"):
    val answer: Call -> Fetcher.Answer = _ => Fetcher.Answer.Answered(200, "not-json")
    mounted("", (_, links) => links.goal(Goal.Slug("missing"), reader), answer) { (container, _) =>
      assert(container.textContent.contains("The server's answer could not be read"))
    }

  test("worklog reads all entries and allows appending without edit or completion controls"):
    val asked = ArrayBuffer.empty[Call]
    val answer: Call -> Fetcher.Answer = call =>
      asked += call
      if call.method == Command.Method.Post then Fetcher.Answer.Answered(200, writeToString(item(2)))
      else Fetcher.Answer.Answered(200, writeToString(listing(Vector(item(1)))))
    mounted("", (_, links) => links.lists(ListState.Kind.Log, writer), answer) { (container, _) =>
      assert(asked.exists(_.path == "/api/queue/log?all=true"))
      assert(container.querySelector("input[type=checkbox]") == null)
      assert(container.querySelector("input[aria-label='Mark done']") == null)
      assert(!buttonLabels(container).contains("edit"))
      click(container, "add entry")
      write(container, label = "entry", text = "Read the source")
      assertEquals(container.querySelectorAll("input[aria-label='reason']").length, 0)
      click(container, "add")
      assert(
        asked.exists(call =>
          call.method == Command.Method.Post && call.path == "/api/queue/log" &&
            call.body.exists(_.contains("\"text\":\"Read the source\""))
        )
      )
      assertEquals(asked.count(_.method == Command.Method.Get), 2)
    }

  test("acquisition writers use the acquisition add operation without research write controls"):
    val held = Entitlements.of(reader.names :+ Permission.Name("library.write"))
    val acquired = readFromString[Worklist]("""{
      "id":7,"list":"acquire","text":"A wanted source","topic":null,"status":"open",
      "reason":null,"createdAt":null,"doneAt":null,"goal":null,"createdBy":null,"closedBy":null,
      "creator":null,"actor":null
    }""")
    val asked = ArrayBuffer.empty[Call]
    val answer: Call -> Fetcher.Answer = call =>
      asked += call
      if call.method == Command.Method.Post then Fetcher.Answer.Answered(200, writeToString(acquired))
      else
        Fetcher.Answer.Answered(
          200,
          writeToString(Worklist.Listed(Worklist.Name("acquire"), Vector(acquired), Vector.empty, Vector.empty, None))
        )
    mounted("", (_, links) => links.lists(ListState.Kind.Acquire, held), answer) { (container, _) =>
      assert(!buttonLabels(container).contains("edit"))
      assert(container.querySelector("input[aria-label='Mark done']") == null)
      click(container, "add item")
      write(container, label = "item", text = "A wanted source")
      enter(container, label = "topic", text = "Bronze")
      assertEquals(
        container.querySelector("input[aria-label='topic']").getAttribute("list"),
        Lists.topicsId
      )
      click(container, "add")
      container.querySelector("textarea[aria-label='item']") match
        case area: HTMLTextAreaElement => assertEquals(area.value, "")
        case _                         => fail("no item field after adding")
      container.querySelector("input[aria-label='topic']") match
        case field: HTMLInputElement => assertEquals(field.value, "Bronze", "the topic stays for the next item")
        case _                       => fail("no topic field after adding")
      assert(
        asked.exists(call =>
          call.method == Command.Method.Post && call.path == "/api/queue/acquire" &&
            call.body.exists(_.contains("\"text\":\"A wanted source\""))
        )
      )
      assertEquals(asked.count(_.method == Command.Method.Get), 2)
    }

  test("a run's or job's page lists what it wrote and ticked off in every list, each linking to its row"):
    val job = QueueItem.Job("6f1c2b0a-1d2e-4f3a-9b8c-7d6e5f4a3b2c")
    val wrote = item(3).modify(_.createdBy).setTo(Some(job))
    val ticked = item(4, "done").modify(_.closedBy).setTo(Some(job))
    val asked = ArrayBuffer.empty[Call]
    val answer: Call -> Fetcher.Answer = call =>
      asked += call
      if call.path.startsWith("/api/queue/tasks") then
        Fetcher.Answer.Answered(200, writeToString(listing(Vector(wrote, ticked))))
      else Fetcher.Answer.Answered(200, writeToString(listing(Vector.empty)))
    mounted("", (_, links) => links.jobItems(job, reader), answer) { (container, hash) =>
      assertEquals(asked.map(_.segments.last).toSet, Set("tasks", "acquire", "log"))
      assert(asked.forall(_.query.contains("job" -> "6f1c2b0a-1d2e-4f3a-9b8c-7d6e5f4a3b2c")), asked.map(_.query))
      assert(asked.forall(_.query.contains("all" -> "true")), asked.map(_.query))
      val rows = container.querySelectorAll("li")
      assertEquals(rows.length, 2)
      assert(rows(0).textContent.startsWith("wrote · Backlog: Read **Bronze**"), rows(0).textContent)
      assert(rows(1).textContent.startsWith("ticked off · "), rows(1).textContent)
      rows(1).querySelector("a") match
        case anchor: HTMLElement => anchor.click()
        case _                   => fail("no item link")
      assertEquals(hash.now().lists.target, Some(QueueItem.Id(4)))
      assertEquals(window.location.pathname, "/research/backlog")
    }
    val none: Call -> Fetcher.Answer = _ => Fetcher.Answer.Answered(200, writeToString(listing(Vector.empty)))
    mounted("", (_, links) => links.jobItems(job, reader), none) { (container, _) =>
      assertEquals(container.textContent, "")
    }

  test("activity Worklog keeps linked items and rich text while polling only when mounted"):
    val calls = ArrayBuffer.empty[Call]
    val ticks = new EventBus[Unit]
    val answer: Call -> Fetcher.Answer = call =>
      calls += call
      Fetcher.Answer.Answered(200, writeToString(listing((1 to 5).map(item(_)).toVector)))
    val transport = Fetcher.scripted(call =>
      if call.path == "/api/config" then Fetcher.Answer.Answered(200, writeToString(settings)) else answer(call)
    )
    mounted(
      "listItem=5&listGoal=bronze",
      (hash, links) =>
        Activity(
          hash,
          Router[Route],
          transport,
          Clock.fixed(Instant.parse("2026-12-28T12:00:00Z"), ZoneOffset.UTC),
          _ => ticks.events,
          Some((held, events) => links.lists(ListState.Kind.Log, held, events))
        ).element(Activity.Tab.Worklog, reader),
      answer
    ) { (container, _) =>
      assertEquals(rows(container).size, 5)
      assertEquals(container.querySelector(s".${Class.QueueTarget.name}").id, "queue-item-5")
      assertEquals(container.querySelector("b").textContent, "Bronze")
      assert(container.querySelector("a[href^='/research/goals/bronze']") != null)
      assert(calls.exists(_.query.contains("goal" -> "bronze")))
      assert(!container.textContent.contains("Add item"))
      val before = calls.size
      ticks.emit(())
      assertEquals(calls.size, before + 1)
    }
    val stopped = calls.size
    ticks.emit(())
    assertEquals(calls.size, stopped)

  test("the worklog shows its newest page and asks for the older one only when asked"):
    val asked = ArrayBuffer.empty[Call]
    val answer: Call -> Fetcher.Answer = call =>
      asked += call
      val older = call.query.collectFirst { case ("before", _) => () }
      val page =
        if older.isDefined then listing(Vector(item(1), item(2)))
        else listing(Vector(item(3), item(4)), older = summon[DomValue[QueueItem.Id]].read("3").toOption)
      Fetcher.Answer.Answered(200, writeToString(page))
    mounted(
      "",
      (hash, links) =>
        Lists(hash, links, Fetcher.scripted(call => answer(call)), settings, reader).element(ListState.Kind.Log),
      answer
    ) { (container, _) =>
      assert(asked.forall(call => !call.query.exists(_._1 == "before")))
      assertEquals(rows(container).size, 2)
      click(container, "Show older")
      assert(asked.exists(_.query.contains("before" -> "3")), asked.map(_.path).mkString(", "))
      assertEquals(rows(container).size, 4)
      assert(!container.textContent.contains("Show older"))
    }

  test("deleting an item asks first, and keeping it sends nothing"):
    val asked = ArrayBuffer.empty[Call]
    val answer: Call -> Fetcher.Answer = call =>
      asked += call
      Fetcher.Answer.Answered(200, writeToString(listing(Vector(item(1)))))
    mounted("", (hash, links) => queuePage(hash, links, writer, answer), answer) { (container, _) =>
      def deletes: Int = asked.count(_.method == Command.Method.Delete)
      click(container, "delete")
      assert(container.textContent.contains("Delete this item?"))
      click(container, "Keep it")
      assertEquals(deletes, 0)
      click(container, "delete")
      click(container, "delete")
      assertEquals(deletes, 1)
    }

  test("typed refusals, malformed answers and unreachable servers are visible on every research surface"):
    val failures = Vector(
      Fetcher.Answer.Answered(
        403,
        """{"outcome":"Refused","problems":[{"group":"grant","case":"NotPermitted","text":"Research refused"}]}"""
      ) -> "Research refused",
      Fetcher.Answer.Answered(200, "not-json") -> "The server's answer could not be read",
      Fetcher.Answer.Unreachable -> "The server does not answer"
    )
    val surfaces: Vector[Research -> HtmlElement] = Vector(
      _.goals(reader),
      _.goal(Goal.Slug("bronze"), reader),
      _.lists(ListState.Kind.Tasks, reader),
      _.lists(ListState.Kind.Acquire, reader),
      _.lists(ListState.Kind.Log, reader)
    )
    failures.foreach { (failure, message) =>
      surfaces.foreach { build =>
        mounted("", (_, links) => build(links), _ => failure) { (container, _) =>
          assert(container.textContent.contains(message), container.textContent)
        }
      }
    }
