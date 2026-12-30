package com.histmersion
package web.library

import api.data.exchange.{Bundle, Merge}
import api.kernel.ApiKey
import api.kernel.operation.{Command, Permission}
import api.library.Citekey
import api.library.sources.Source
import api.personal.{Bookmark, Note, PersonalOperations, ReadMark, Target}
import api.samples.settings.SettingsSamples
import kernel.boundary.dom.DomValue
import web.kernel.entitlement.Entitlements
import web.kernel.request.{Call, Fetcher}
import web.kernel.route.HashState
import web.widgets.ContextMenu
import web.windows.{Px, UiState, WindowKey}

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import com.raquo.laminar.api.L.{div, render, EventBus, EventStream, HtmlElement, Var}
import munit.FunSuite
import org.scalajs.dom.{document, window, Element, Event, HTMLElement, HTMLInputElement, HTMLTextAreaElement}

import java.time.{Clock, Instant, ZoneOffset}

final class LibraryUiSuite extends FunSuite:
  private val key = Citekey("smith2001")
  private lazy val shown = readFromString[Source.Shown](
    """{"source":{"citekey":"smith2001","uid":"00000000-0000-0000-0000-000000000001",
       "title":"The book","authors":["Smith"],"doi":null,"year":null,"venue":null,"status":"current",
       "topics":[],"regions":[],"tags":[],"periodStart":null,"periodEnd":null,"summary":"The summary",
       "notes":null,"provenance":null,"ocrMarkdown":null,
       "creator":{"kind":"manual","surface":"web","plugin":null,"workflow":null,"agent":null,"job":null},
       "createdAt":"2001-01-01","updatedAt":"2001-01-01T00:00:00Z","origin":"00000000-0000-0000-0000-000000000002"},
       "findings":[],"formatting":[],"illustration":null}"""
  )
  private val source = shown.source

  private def mounted(element: HtmlElement)(run: Element => Unit): Unit =
    val container = document.createElement("div")
    val _ = document.body.appendChild(container)
    val root = render(container, element)
    try run(container)
    finally
      val _ = root.unmount()
      val _ = document.body.removeChild(container)

  private def button(container: Element, text: String): HTMLElement =
    val buttons = container.querySelectorAll("button")
    Vector
      .tabulate(buttons.length)(buttons(_))
      .collectFirst {
        case element: HTMLElement if element.textContent == text => element
      }
      .getOrElse(fail(s"No button '$text': ${container.textContent}"))

  private def personal(transport: Fetcher): MyLibrary =
    MyLibrary(
      HashState[UiState],
      _ => (),
      () => (),
      transport,
      Clock.fixed(Instant.parse("2026-12-29T12:00:00Z"), ZoneOffset.UTC)
    )

  private def editor(transport: Fetcher): SourceEditor =
    val held = Entitlements.of(Vector(Permission.Name("library.read"), Permission.Name("library.write")))
    SourceEditor(
      source = source,
      reading = held.allowed[Permission.LibraryRead].getOrElse(fail("No read grant")),
      writing = held.allowed[Permission.LibraryWrite].getOrElse(fail("No write grant")),
      transport = transport,
      open = _ => ()
    )

  test("merge restores the saved session, keeps each decision, then applies the plan after asking"):
    val calls = Vector.newBuilder[Call]
    val pending = new EventBus[Fetcher.Answer]
    val saved =
      Merge.Session(Bundle.Digest("bundle"), MergeView.empty, Some(Bundle.Time.lift.rewrapped(source.updatedAt)))
    def plan(decision: String): String = s"""{"bundleId":"00000000-0000-0000-0000-000000000001",
      "from":{"id":"00000000-0000-0000-0000-000000000002","label":"theirs"},
      "into":{"id":"00000000-0000-0000-0000-000000000003","label":"mine"},
      "formatVersion":1,"schemaVersion":"1","asOf":null,"planHash":"hash",
      "matches":{"sources":1,"byUid":0,"byLedger":0,"byStrongKey":1,"byScore":0,
        "undecided":0,"unmatched":0,"deletedHere":0},
      "sources":[],"issues":[{"id":"i1","kind":"title-differs","severity":"blocking","entity":"source",
        "title":"The titles differ","left":{"uid":"00000000-0000-0000-0000-000000000005","label":"smith2001","lines":[]},
        "right":null,"why":[],"options":["keep-left","keep-right"],"suggested":null,"condition":null,
        "decision":$decision,"decidedBy":null,"detail":null}],
      "info":[],"problems":[],"resolutionErrors":[],
      "resolved":0,"changes":1,"template":"resolve: []","ok":true}"""
    val decided = Var(false)
    val transport = new Fetcher:
      def open(key: ApiKey): EventStream[Fetcher.Answer] = EventStream.empty
      def send(call: Call): EventStream[Fetcher.Answer] =
        calls += call
        if call.path == "/api/merge/apply" then pending.events
        else
          val answer = call.path match
            case "/api/merge/sessions/bundle" =>
              if call.method == Command.Method.Put then decided.set(true)
              writeToString(saved)
            case "/api/merge/plan" => plan(if decided.now() then "\"keep-left\"" else "null")
            case _                 => "[]"
          EventStream.fromValue(Fetcher.Answer.Answered(200, answer))
    val held = Entitlements.of(Vector(Permission.Name("settings.read"), Permission.Name("settings.write")))
    window.location.hash = ""
    mounted(MergeView(HashState[UiState], held, transport, SettingsSamples.uiConfig, _ => ()).element) { container =>
      container.querySelector("input[aria-label='Bundle digest']") match
        case input: HTMLInputElement => input.value = "bundle"; val _ = input.dispatchEvent(new Event("input"))
        case _                       => fail("No bundle input")
      val _ = container.querySelector("form").dispatchEvent(new Event("submit"))
      assertEquals(calls.result().count(_.path == "/api/merge/plan"), 1)
      assert(container.textContent.contains("1 of 1 to decide"), container.textContent)
      container.querySelector("input[type='radio']") match
        case radio: HTMLInputElement => radio.checked = true; val _ = radio.dispatchEvent(new Event("change"))
        case _                       => fail("No decision")
      val change = readFromString[Merge.Session.Change](
        calls.result().filter(_.method == Command.Method.Put).last.body.get
      )
      assert(change.expected.equals(saved.updatedAt))
      assertEquals(change.resolutions.resolve.map(_.decision), Vector(Merge.Text("keep-left")))
      assert(container.textContent.contains("0 of 1 to decide"), container.textContent)
      button(container, "apply the merge (1 change)").click()
      button(container, "apply now").click()
      val asked = readFromString[Merge.Apply.Request](calls.result().last.body.get)
      assertEquals(asked.planHash, Merge.Hash("hash"))
      pending.emit(
        Fetcher.Answer.Answered(
          200,
          """{"job":"00000000-0000-0000-0000-000000000004",
        "state":"running","bundle":"bundle","planHash":"hash","elapsedMs":3000,"result":null,"problems":null}"""
        )
      )
      assert(container.textContent.contains("Applying plan hash: 3 s so far"), container.textContent)
      assert(window.location.hash.contains("bundle=bundle"), window.location.hash)
    }
    window.location.hash = ""

  test("a merge reader without settings writes sees no decision controls"):
    val transport = Fetcher.scripted(_ => Fetcher.Answer.Answered(200, "[]"))
    val held = Entitlements.of(Vector(Permission.Name("settings.read")))
    mounted(MergeView(HashState[UiState], held, transport, SettingsSamples.uiConfig, _ => ()).element) { container =>
      assertEquals(container.querySelectorAll("input[type='file']").length, 0)
    }

  test("a merge review named in the address opens again after a reload"):
    val calls = Vector.newBuilder[Call]
    val transport = Fetcher.scripted { call => calls += call; Fetcher.Answer.Answered(404, "{}") }
    val held = Entitlements.of(Vector(Permission.Name("settings.read")))
    window.location.hash = "#bundle=kept"
    try
      mounted(MergeView(HashState[UiState], held, transport, SettingsSamples.uiConfig, _ => ()).element) { _ =>
        assert(calls.result().exists(_.path == "/api/merge/sessions/kept"), calls.result().map(_.path).toString)
      }
    finally window.location.hash = ""

  test("a Library reader sees the source and page links without write controls"):
    val calls = Vector.newBuilder[Call]
    val transport = Fetcher.scripted { call =>
      calls += call
      Fetcher.Answer.Answered(
        200,
        if call.segments == Vector("api", "sources", "smith2001") then writeToString(shown) else "[]"
      )
    }
    val held = Entitlements.of(Vector(Permission.Name("library.read")))
    mounted(ReadingPane(transport, personal(transport)).pane(WindowKey.Source(key), held, None)) { container =>
      assert(container.textContent.contains("The book"))
      assert(container.textContent.contains("The summary"))
      assert(!container.textContent.contains("Edit source"))
      assert(!container.textContent.contains("Add note"))
      assertEquals(container.querySelector("a[target=_blank]").getAttribute("href"), "/source/smith2001")
    }
    val requests = calls.result()
    assert(requests.forall(_.method == Command.Method.Get))
    assert(requests.exists(_.query.contains("body" -> "false")))

  test("missing Library permission sends no source or graph requests"):
    val calls = Vector.newBuilder[Call]
    val transport = Fetcher.scripted { call => calls += call; Fetcher.Answer.Unreachable }
    val pane = ReadingPane(transport, personal(transport))
    mounted(pane.element(WindowKey.Source(key), Entitlements.none))(_ => ())
    mounted(pane.element(WindowKey.Graph(key), Entitlements.none))(_ => ())
    assertEquals(calls.result(), Vector.empty)

  test("source edits carry the conflict guard and preserve unrelated findings and body"):
    val calls = Vector.newBuilder[Call]
    val transport = Fetcher.scripted { call => calls += call; Fetcher.Answer.Answered(200, writeToString(shown)) }
    mounted(editor(transport).element) { container =>
      container.querySelector("input") match
        case input: HTMLInputElement => input.value = "A new title"; val _ = input.dispatchEvent(new Event("input"))
        case _                       => fail("No title input")
      val _ = container.querySelector("form").dispatchEvent(new Event("submit"))
    }
    val written = calls.result().last
    assertEquals(written.method, Command.Method.Patch)
    val patch = readFromString[Source.Patch](written.body.getOrElse(fail("No patch")))
    assertEquals(patch.ifUpdatedAt, Some(source.updatedAt))
    assertEquals(patch.metadata.flatMap(_.title), Some(Some(Source.Title("A new title"))))
    assertEquals(patch.findings, None)
    assertEquals(patch.body, None)
    assertEquals(patch.period, None)
    assertEquals(patch.regions, None)
    assertEquals(patch.metadata.flatMap(_.authors), None)

  test("saving an edited source refreshes the matching open reader"):
    val calls = Vector.newBuilder[Call]
    val transport = Fetcher.scripted { call =>
      calls += call
      Fetcher.Answer.Answered(
        200,
        if call.segments == Vector("api", "sources", "smith2001") then writeToString(shown) else "[]"
      )
    }
    val changed = new EventBus[Citekey]
    val held = Entitlements.of(Vector(Permission.Name("library.read"), Permission.Name("library.write")))
    val pane = ReadingPane(transport, personal(transport), changed = changed.events, saved = changed.emit)
    mounted(div(pane.pane(WindowKey.Source(key), held, None), pane.element(WindowKey.EditSource(key), held))) {
      container =>
        def reads: Int = calls
          .result()
          .count(call => call.method == Command.Method.Get && call.segments == Vector("api", "sources", "smith2001"))
        val before = reads
        changed.emit(Citekey("other"))
        assertEquals(reads, before)
        container.querySelector(".library-editor input") match
          case input: HTMLInputElement => input.value = "A new title"; val _ = input.dispatchEvent(new Event("input"))
          case _                       => fail("No title input")
        val _ = container.querySelector(".library-editor").dispatchEvent(new Event("submit"))
        assertEquals(reads, before + 1)
    }

  test("an unparseable year cannot silently turn into a source-field clear"):
    val calls = Vector.newBuilder[Call]
    val transport = Fetcher.scripted { call => calls += call; Fetcher.Answer.Answered(200, writeToString(shown)) }
    mounted(editor(transport).element) { container =>
      container.querySelectorAll("input")(1) match
        case input: HTMLInputElement => input.value = "not a year"; val _ = input.dispatchEvent(new Event("input"))
        case _                       => fail("No year input")
      val _ = container.querySelector("form").dispatchEvent(new Event("submit"))
      assertEquals(calls.result().filterNot(_.path == "/api/config"), Vector.empty)
      assert(container.textContent.contains("'not a year' is not a publication year"))
    }

  test("saving an unchanged source sends nothing and says so"):
    val calls = Vector.newBuilder[Call]
    val transport = Fetcher.scripted { call => calls += call; Fetcher.Answer.Answered(200, writeToString(shown)) }
    mounted(editor(transport).element) { container =>
      val _ = container.querySelector("form").dispatchEvent(new Event("submit"))
      assertEquals(calls.result().filterNot(_.path == "/api/config"), Vector.empty)
      assert(container.textContent.contains("Nothing changed."))
    }

  test("a conflicting save says so and reloads the current version"):
    val calls = Vector.newBuilder[Call]
    val refused = """{"outcome":"Conflict","problems":[{"group":"library","case":"Stale","text":"changed"}]}"""
    val transport = Fetcher.scripted { call =>
      calls += call
      if call.method == Command.Method.Patch then Fetcher.Answer.Answered(409, refused)
      else Fetcher.Answer.Answered(200, writeToString(shown))
    }
    mounted(editor(transport).element) { container =>
      container.querySelector("input") match
        case input: HTMLInputElement => input.value = "A new title"; val _ = input.dispatchEvent(new Event("input"))
        case _                       => fail("No title input")
      val _ = container.querySelector("form").dispatchEvent(new Event("submit"))
      assert(container.textContent.contains("Someone else changed this source"), container.textContent)
      assertEquals(
        calls.result().filterNot(_.path == "/api/config").map(_.method),
        Vector(Command.Method.Patch, Command.Method.Get)
      )
      container.querySelector("input") match
        case input: HTMLInputElement => assertEquals(input.value, LibraryPage.written(source.title))
        case _                       => fail("No title input")
    }

  test("a personal reader has no bookmark, note or reading writes"):
    val calls = Vector.newBuilder[Call]
    val transport = Fetcher.scripted { call => calls += call; Fetcher.Answer.Answered(200, "[]") }
    val held = Entitlements.of(Vector(Permission.Name("personal.read")))
    mounted(personal(transport).item(MyLibrary.source(key), Target.Title("The book"), held)) { container =>
      assertEquals(container.querySelectorAll("button").length, 0)
    }
    assert(calls.result().forall(_.method == Command.Method.Get))

  test("a row's bookmark and read actions refresh their own state through the personal operations"):
    val bookmark = Bookmark(
      id = summon[DomValue[Bookmark.Id]].read("00000000-0000-0000-0000-000000000003").toOption.get,
      target = MyLibrary.source(key),
      title = Target.Title("The book"),
      label = None,
      createdAt = Bookmark.At.lift.rewrapped(source.updatedAt),
      updatedAt = Bookmark.At.lift.rewrapped(source.updatedAt)
    )
    val bookmarked: Var[Option[Bookmark]] = Var(None)
    val read: Var[ReadMark.Read] = Var(ReadMark.Read(literal = false))
    def marked: ReadMark = ReadMark(
      kind = Target.Kind.Source,
      id = Target.Key.lift.rewrapped(key),
      title = Target.Title("The book"),
      read = read.now(),
      readAt = None,
      openedAt = None
    )
    val calls = Vector.newBuilder[Call]
    val transport = Fetcher.scripted { call =>
      calls += call
      val answer = (call.method, call.segments) match
        case (Command.Method.Get, Vector("api", "bookmarks")) =>
          writeToString(bookmarked.now().toVector)(using PersonalOperations.bookmarksJson)
        case (Command.Method.Post, Vector("api", "bookmarks")) =>
          val asked = readFromString[Bookmark.New](call.body.get)
          assertEquals(asked.target.id, Some(Target.Key.lift.rewrapped(key)))
          bookmarked.set(Some(bookmark))
          writeToString(bookmark)
        case (Command.Method.Delete, Vector("api", "bookmarks", _)) => bookmarked.set(None); writeToString(bookmark)
        case (Command.Method.Get, Vector("api", "reading"))         =>
          writeToString(Vector(marked))(using PersonalOperations.readingJson)
        case (Command.Method.Put, Vector("api", "reading")) =>
          read.set(readFromString[ReadMark.Set](call.body.get).read)
          writeToString(marked)
        case _ => "[]"
      Fetcher.Answer.Answered(200, answer)
    }
    val held = Entitlements.of(Vector(Permission.Name("personal.read"), Permission.Name("personal.write")))
    val mine = personal(transport)
    def opened(): Unit = mine.menu.show(
      ContextMenu.Open(
        title = "Actions: The book",
        entries =
          mine.entries(MyLibrary.Item(MyLibrary.source(key), "/source/smith2001", Target.Title("The book"), None)),
        x = Px.of(0),
        y = Px.of(0),
        back = None
      )
    )
    val item = mine.marking(MyLibrary.source(key), Target.Title("The book"), held)
    mounted(div(mine.binders(held), item, mine.menu.element)) { container =>
      button(container, "Bookmark").click()
      assert(bookmarked.now().isDefined)
      button(container, "Bookmarked").click()
      assertEquals(bookmarked.now(), None)
      button(container, "Mark as read").click()
      assertEquals(read.now(), ReadMark.Read(literal = true))
      button(container, "Mark as unread").click()
      assertEquals(read.now(), ReadMark.Read(literal = false))
      opened()
      assertEquals(
        container.querySelectorAll(".context-menu-item").length,
        5,
        "copy the text, Markdown and link, bookmark, open in a new tab"
      )
      def entry(label: String): HTMLElement =
        val found = container.querySelectorAll(".context-menu-item")
        Vector
          .tabulate(found.length)(found(_))
          .collectFirst { case element: HTMLElement if element.textContent == label => element }
          .getOrElse(fail(s"No menu entry '$label'"))
      entry("Bookmark").click()
      assert(bookmarked.now().isDefined)
      assertEquals(container.querySelectorAll(".context-menu").length, 0)
      opened()
      entry("Remove the bookmark").click()
      assertEquals(bookmarked.now(), None)
    }
    assert(calls.result().exists(_.method == Command.Method.Delete))

  test("a failed note save retains the draft across closing and reopening"):
    val transport = Fetcher.scripted(call =>
      if call.method == Command.Method.Get then Fetcher.Answer.Answered(200, "[]") else Fetcher.Answer.Unreachable
    )
    val held = Entitlements.of(Vector(Permission.Name("personal.read"), Permission.Name("personal.write")))
    val mine = personal(transport)
    def item: HtmlElement = mine.item(MyLibrary.source(key), Target.Title("The book"), held)
    mounted(item) { container =>
      button(container, "Add note").click()
      container.querySelector("textarea") match
        case input: HTMLTextAreaElement =>
          input.value = "A retained draft"; val _ = input.dispatchEvent(new Event("input"))
        case _ => fail("No draft input")
      val _ = container.querySelector("form").dispatchEvent(new Event("submit"))
      assert(container.textContent.contains("server"))
    }
    mounted(item) { container =>
      button(container, "Add note").click()
      container.querySelector("textarea") match
        case input: HTMLTextAreaElement => assertEquals(input.value, "A retained draft")
        case _                          => fail("No retained draft")
    }

  test("a saved note clears its draft and its preview renders Markdown"):
    val note = Note(
      id = summon[DomValue[Note.Id]].read("00000000-0000-0000-0000-000000000004").toOption.get,
      target = MyLibrary.source(key),
      text = Note.Text("**New note**"),
      title = Target.Title("The book"),
      createdAt = Note.At.lift.rewrapped(source.updatedAt),
      updatedAt = Note.At.lift.rewrapped(source.updatedAt)
    )
    val transport = Fetcher.scripted(call =>
      Fetcher.Answer.Answered(
        200,
        if call.method == Command.Method.Post && call.segments == Vector("api", "notes") then writeToString(note)
        else "[]"
      )
    )
    val held = Entitlements.of(Vector(Permission.Name("personal.read"), Permission.Name("personal.write")))
    val mine = personal(transport)
    mounted(mine.item(MyLibrary.source(key), Target.Title("The book"), held)) { container =>
      button(container, "Add note").click()
      container.querySelector("textarea") match
        case input: HTMLTextAreaElement => input.value = "**New note**"; val _ = input.dispatchEvent(new Event("input"))
        case _                          => fail("No note input")
      button(container, "Preview").click()
      assertEquals(container.querySelector("strong").textContent, "New note")
      val _ = container.querySelector("form").dispatchEvent(new Event("submit"))
      button(container, "Add note").click()
      container.querySelector("textarea") match
        case input: HTMLTextAreaElement => assertEquals(input.value, "")
        case _                          => fail("No new note input")
    }

  test("deleting a note asks first, and keeping it sends nothing"):
    val note = Note(
      id = summon[DomValue[Note.Id]].read("00000000-0000-0000-0000-000000000005").toOption.get,
      target = MyLibrary.source(key),
      text = Note.Text("Kept note"),
      title = Target.Title("The book"),
      createdAt = Note.At.lift.rewrapped(source.updatedAt),
      updatedAt = Note.At.lift.rewrapped(source.updatedAt)
    )
    val calls = Vector.newBuilder[Call]
    val transport = Fetcher.scripted { call =>
      calls += call
      val answer =
        if call.method == Command.Method.Delete then writeToString(note)
        else if call.segments == Vector("api", "notes") then s"[${writeToString(note)}]"
        else "[]"
      Fetcher.Answer.Answered(200, answer)
    }
    val held = Entitlements.of(Vector(Permission.Name("personal.read"), Permission.Name("personal.write")))
    def deletes: Int = calls.result().count(_.method == Command.Method.Delete)
    mounted(personal(transport).item(MyLibrary.source(key), Target.Title("The book"), held)) { container =>
      assert(container.textContent.contains("Kept note"), calls.result().map(_.path).mkString(" "))
      button(container, "Delete note").click()
      assert(container.textContent.contains("Delete this note? It cannot be brought back here."))
      button(container, "Keep it").click()
      assertEquals(deletes, 0)
      button(container, "Delete note").click()
      button(container, "Delete note").click()
      assertEquals(deletes, 1)
    }

  test("a note draft survives unmounting and can be discarded without a write"):
    val calls = Vector.newBuilder[Call]
    val transport = Fetcher.scripted { call =>
      calls += call
      Fetcher.Answer.Answered(200, "[]")
    }
    val held = Entitlements.of(Vector(Permission.Name("personal.read"), Permission.Name("personal.write")))
    val mine = personal(transport)
    def item: HtmlElement = mine.item(MyLibrary.source(key), Target.Title("The book"), held)
    mounted(item) { container =>
      button(container, "Add note").click()
      container.querySelector("textarea") match
        case input: HTMLTextAreaElement =>
          input.value = "**Unsaved draft**"; val _ = input.dispatchEvent(new Event("input"))
        case _ => fail("No draft input")
    }
    mounted(item) { container =>
      button(container, "Add note").click()
      container.querySelector("textarea") match
        case input: HTMLTextAreaElement => assertEquals(input.value, "**Unsaved draft**")
        case _                          => fail("No restored draft")
      button(container, "Discard draft").click()
    }
    mounted(item) { container =>
      button(container, "Add note").click()
      container.querySelector("textarea") match
        case input: HTMLTextAreaElement => assertEquals(input.value, "")
        case _                          => fail("No cleared draft")
    }
    assert(
      !calls.result().exists(call => call.method == Command.Method.Post && call.segments == Vector("api", "notes"))
    )
