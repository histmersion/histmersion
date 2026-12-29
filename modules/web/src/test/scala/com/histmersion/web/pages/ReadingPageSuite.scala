package com.histmersion
package web.pages

import api.kernel.operation.Command
import api.kernel.style.Class
import api.samples.settings.SettingsSamples
import api.settings.{Field, Page, Write}
import web.explore.Filter
import web.kernel.request.{Call, Fetcher}
import web.shell.{LibrarySection, ResearchSection, Route}

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import com.raquo.laminar.api.L.render
import hearth.kindlings.optics.syntax.*
import munit.FunSuite
import org.scalajs.dom.{
  document,
  Element,
  EventTarget,
  HTMLButtonElement,
  KeyboardEvent,
  KeyboardEventInit,
  MouseEvent,
  MouseEventInit
}

import scala.collection.mutable.ArrayBuffer

final class ReadingPageSuite extends FunSuite:
  private def settings(stored: Option[Field.Value]): Page = Page(
    file = None,
    exists = Page.Exists(literal = true),
    version = Page.Version("first"),
    sections = Vector(
      Page.Section(
        Field.Section("ui"),
        Field.Doc("Page settings"),
        Vector(
          Field(
            TextWidth.key,
            Field.Section("ui"),
            Field.Kind.Text,
            Field.Doc("the pages' text width"),
            default = Some(Field.Value("\"reading\"")),
            value = stored,
            effective = stored.orElse(Some(Field.Value("\"reading\""))),
            Field.Source.File,
            None,
            None,
            None,
            None,
            resolved = None
          )
        )
      )
    ),
    problems = Vector.empty,
    restartable = Page.Restartable(literal = false),
    setupDue = Page.SetupDue(literal = false)
  )

  private val written = SettingsSamples.written
    .modify(_.changed)
    .setTo(Vector(TextWidth.key))
    .modify(_.version)
    .setTo(Page.Version("second"))

  private def session(permissions: Vector[String]): String =
    permissions
      .map(name => s"\"$name\"")
      .mkString("""{"principal":"local","permissions":[""", ",", """],"operations":[]}""")

  private def mark(id: String): Element =
    val found = document.createElement("mark")
    found.id = id
    found.textContent = "sea"
    found

  private def mounted(transport: Fetcher, revealed: ArrayBuffer[Element])(run: Element => Unit): Unit =
    val content = document.createElement("main")
    content.id = "page-content"
    val nav = document.createElement("p")
    nav.setAttribute("data-matches", "2")
    val next = document.createElement("a")
    next.setAttribute("href", "#hl1")
    next.textContent = "next ▼"
    val _ = nav.appendChild(next)
    val _ = content.appendChild(nav)
    val _ = content.appendChild(mark("hl1"))
    val _ = content.appendChild(mark("hl2"))
    val _ = document.body.appendChild(content)
    val holder = document.createElement("div")
    val _ = document.body.insertBefore(holder, content)
    val root = render(holder, ReadingPage(transport, found => revealed += found, ReadingPage.Kind.Source).element)
    try run(holder)
    finally
      val _ = root.unmount()
      val _ = document.body.removeChild(holder)
      val _ = document.body.removeChild(content)
      document.body.classList.remove(Class.IsWide.name)

  private def scripted(
      calls: ArrayBuffer[Call],
      permissions: Vector[String],
      stored: Option[Field.Value],
      saved: Fetcher.Answer
  ): Fetcher =
    Fetcher.scripted { call =>
      calls += call
      (call.segments, call.method) match
        case (Vector("api", "session"), _)                   => Fetcher.Answer.Answered(200, session(permissions))
        case (Vector("api", "settings"), Command.Method.Get) =>
          Fetcher.Answer.Answered(200, writeToString(settings(stored)))
        case (Vector("api", "settings"), Command.Method.Post) => saved
        case _                                                => Fetcher.Answer.Unreachable
    }

  private def button(container: Element, text: String): Option[HTMLButtonElement] =
    val listed = container.querySelectorAll("button")
    Vector.tabulate(listed.length)(listed(_)).collectFirst {
      case found: HTMLButtonElement if found.textContent == text => found
    }

  private def pressed(target: EventTarget, name: String): Unit =
    val init = new KeyboardEventInit {}
    init.key = name
    init.bubbles = true
    val _ = target.dispatchEvent(new KeyboardEvent("keydown", init))

  private def current: Vector[Boolean] =
    val listed = document.querySelectorAll("#page-content mark")
    Vector.tabulate(listed.length)(listed(_)).map(_.classList.contains(Class.IsCurrent.name))

  private def wide: Boolean = document.body.classList.contains(Class.IsWide.name)

  test("the saved width is applied, and the owner's choice is written back as the one setting"):
    val calls = ArrayBuffer.empty[Call]
    val saved = Fetcher.Answer.Answered(200, writeToString(written))
    mounted(
      scripted(calls, Vector("settings.read", "settings.write"), Some(Field.Value("\"wide\"")), saved),
      ArrayBuffer.empty
    ) { tools =>
      assert(wide)
      assertEquals(button(tools, TextWidth.Wide.label).map(_.getAttribute("aria-pressed")), Some("true"))
      button(tools, TextWidth.Reading.label).getOrElse(fail("no reading button")).click()
      assert(!wide)
      val sent = calls.filter(_.method == Command.Method.Post).toVector
      assertEquals(sent.map(_.path), Vector("/api/settings"))
      assertEquals(readFromString[Write](sent.head.body.getOrElse(fail("no body"))), TextWidth.write(TextWidth.Reading))
      assertEquals(button(tools, TextWidth.Reading.label).map(_.getAttribute("aria-pressed")), Some("true"))
    }

  test("a choice the server did not save says so and the page returns to the saved width"):
    val calls = ArrayBuffer.empty[Call]
    val transport =
      scripted(
        calls,
        Vector("settings.read", "settings.write"),
        Some(Field.Value("\"wide\"")),
        Fetcher.Answer.Unreachable
      )
    mounted(transport, ArrayBuffer.empty) { tools =>
      button(tools, TextWidth.Reading.label).getOrElse(fail("no reading button")).click()
      assert(tools.textContent.contains("the width was not saved"), tools.textContent)
      assert(wide)
    }

  test("a reader sees the saved width but no control, and one without settings.read the reading width"):
    val calls = ArrayBuffer.empty[Call]
    val saved = Fetcher.Answer.Unreachable
    mounted(scripted(calls, Vector("settings.read"), Some(Field.Value("\"wide\"")), saved), ArrayBuffer.empty) {
      tools =>
        assert(wide)
        assertEquals(button(tools, TextWidth.Wide.label), None)
    }
    mounted(scripted(calls, Vector("library.read"), Some(Field.Value("\"wide\"")), saved), ArrayBuffer.empty) { tools =>
      assert(!wide)
      assertEquals(tools.querySelectorAll("button").length, 0)
    }
    assert(!calls.exists(_.method == Command.Method.Post))

  test("n and the next link step through the marks in order and begin again; typing in a field does not"):
    val revealed = ArrayBuffer.empty[Element]
    mounted(scripted(ArrayBuffer.empty, Vector("library.read"), None, Fetcher.Answer.Unreachable), revealed) { _ =>
      pressed(document, "n")
      assertEquals(current, Vector(true, false))
      val init = new MouseEventInit {}
      init.bubbles = true
      init.cancelable = true
      val click = new MouseEvent("click", init)
      val _ = document.querySelector("[data-matches] a").dispatchEvent(click)
      assert(click.defaultPrevented)
      assertEquals(current, Vector(false, true))
      pressed(document, "n")
      assertEquals(current, Vector(true, false))
      val field = document.createElement("input")
      val _ = document.body.appendChild(field)
      pressed(field, "n")
      val _ = document.body.removeChild(field)
      assertEquals(current, Vector(true, false))
      assertEquals(revealed.map(_.id).toVector, Vector("hl1", "hl2", "hl1"))
    }

  test("the reading page's top bar leaves for the page it names, carrying the words typed in its search"):
    assertEquals(ReadingPage.Kind.of(Some("article")), ReadingPage.Kind.Article)
    assertEquals(ReadingPage.Kind.of(Some("source")), ReadingPage.Kind.Source)
    assertEquals(ReadingPage.Kind.of(None), ReadingPage.Kind.Source)
    assertEquals(ReadingPage.Kind.Article.route, Route.Library(LibrarySection.Articles))
    assertEquals(ReadingPage.address(Route.Research(ResearchSection.Decisions), Filter.none), "/research/decisions")
    val searched =
      ReadingPage.address(Route.Library(LibrarySection.Sources), Filter.none.searching(Filter.words("walls")))
    assert(searched.startsWith("/library/sources#"), searched)
    assert(searched.contains("walls"), searched)
