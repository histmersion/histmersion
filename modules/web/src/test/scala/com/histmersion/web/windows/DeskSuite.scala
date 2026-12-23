package com.histmersion
package web.windows

import api.kernel.style.Class
import api.library.Citekey
import api.library.sources.Source
import web.kernel.route.HashState

import com.raquo.laminar.api.L.{div, p, render, textToTextNode, HtmlElement}
import munit.FunSuite
import org.scalajs.dom.{document, window, Element, Event, HTMLElement, KeyboardEvent, KeyboardEventInit}

import scala.scalajs.js.undefined

final class DeskSuite extends FunSuite:
  private def address(fragment: String): Unit =
    val here = window.location.href.takeWhile(_ != '#')
    window.history.replaceState(undefined, "", if fragment.isEmpty then here else s"$here#$fragment")

  private def content(key: WindowKey): HtmlElement = p(s"content of ${key.wire}")

  private def mounted(run: (Desk, Element) => Unit): Unit =
    val container = document.createElement("div")
    val _ = document.body.appendChild(container)
    val desk = Desk(HashState[UiState], content)
    val root = render(container, div(desk.element, desk.taskBar))
    try run(desk, container)
    finally
      val _ = root.unmount()
      val _ = document.body.removeChild(container)

  private def all(container: Element, look: Class): Vector[Element] =
    val found = container.querySelectorAll(s".${look.name}")
    Vector.tabulate(found.length)(index => found(index))

  private def one(container: Element, look: Class): HTMLElement =
    all(container, look) match
      case Vector(element: HTMLElement) => element
      case other                        => fail(s"expected one .${look.name}, found ${other.size}")

  private def has(element: Element, look: Class): Boolean = element.classList.contains(look.name)

  test("opening a window shows it with its title and content, and the address names it"):
    address("")
    mounted { (desk, container) =>
      desk.open(WindowKey.About)
      val shown = one(container, Class.WmWindow)
      assertEquals(one(container, Class.WmTitle).textContent, "About Histmersion")
      assertEquals(one(container, Class.WmContent).textContent, "content of about")
      assertEquals(shown.getAttribute("aria-label"), "About Histmersion")
      assertEquals(window.location.hash, "#open=about")
      assert(has(one(container, Class.WmTaskbar), Class.IsHidden))
    }

  test("an opened window takes the focus, and closing it gives the focus back to what opened it"):
    address("")
    mounted { (desk, container) =>
      val opener = document.createElement("button") match
        case button: HTMLElement => button
        case _                   => fail("no button")
      val _ = container.appendChild(opener)
      opener.focus()
      desk.open(WindowKey.About)
      val shown = one(container, Class.WmWindow)
      assert(document.activeElement eq shown, String.valueOf(document.activeElement))
      opener.focus()
      desk.open(WindowKey.About)
      assert(document.activeElement eq shown)
      desk.close(WindowKey.About)
      assert(document.activeElement eq opener, String.valueOf(document.activeElement))
    }

  test("a loaded item's title labels its window and its task-bar entry"):
    address("")
    mounted { (desk, container) =>
      desk.open(WindowKey.About)
      desk.retitle(WindowKey.About, WindowKey.Caption("The loaded item"))
      assertEquals(one(container, Class.WmTitle).textContent, "The loaded item")
      assertEquals(one(container, Class.WmWindow).getAttribute("aria-label"), "The loaded item")
      all(container, Class.BtnIcon).head match
        case minimise: HTMLElement => minimise.click()
        case _                     => fail("No minimise button")
      assertEquals(one(container, Class.WmTaskbarBtn).textContent, "The loaded item")
      desk.close(WindowKey.About)
      desk.open(WindowKey.About)
      assertEquals(one(container, Class.WmTitle).textContent, "About Histmersion")
    }

  test("a window's place crosses as custom properties, in numbers the stylesheet turns into pixels"):
    address("")
    mounted { (desk, container) =>
      desk.open(WindowKey.Jobs)
      val shown = one(container, Class.WmWindow)
      Vector("--win-left", "--win-top", "--win-width", "--win-height", "--win-layer").foreach { property =>
        val written = shown.style.getPropertyValue(property)
        assert(written.toDoubleOption.isDefined, s"$property = '$written'")
      }
    }

  test("loaded graph captions follow the dialog and task bar and clear on close"):
    address("")
    mounted { (desk, container) =>
      val key = WindowKey.Graph(Citekey("fixture-source"))
      desk.open(key)
      desk.retitle(key, WindowKey.Caption.graph(Source.Title("Fixture title")))
      assertEquals(one(container, Class.WmTitle).textContent, "Citation graph · Fixture title")
      assertEquals(one(container, Class.WmWindow).getAttribute("aria-label"), "Citation graph · Fixture title")
      all(container, Class.BtnIcon).head match
        case minimise: HTMLElement => minimise.click()
        case _                     => fail("no minimise button")
      assertEquals(one(container, Class.WmTaskbarBtn).textContent, "Citation graph · Fixture title")
      desk.close(key)
      desk.open(key)
      assertEquals(one(container, Class.WmTitle).textContent, "Citation graph")
    }

  test("minimising moves the window to the task bar, and its button brings it back"):
    address("")
    mounted { (desk, container) =>
      desk.open(WindowKey.Log)
      all(container, Class.BtnIcon).head match
        case minimise: HTMLElement => minimise.click()
        case _                     => fail("no minimise button")
      assert(has(one(container, Class.WmWindow), Class.IsMinimised))
      assert(!has(one(container, Class.WmTaskbar), Class.IsHidden))
      val restore = one(container, Class.WmTaskbarBtn)
      assertEquals(restore.textContent, "Worklog")
      restore.click()
      assert(!has(one(container, Class.WmWindow), Class.IsMinimised))
      assertEquals(all(container, Class.WmTaskbarBtn), Vector.empty)
    }

  test("closing removes the window and its entry in the address; Escape closes the uppermost"):
    address("")
    mounted { (desk, container) =>
      desk.open(WindowKey.About)
      desk.open(WindowKey.Jobs)
      all(container, Class.WmClose).last match
        case close: HTMLElement => close.click()
        case _                  => fail("no close button")
      assertEquals(window.location.hash, "#open=about")
      val init = new KeyboardEventInit {}
      init.key = "Escape"
      desk.open(WindowKey.Log)
      assertEquals(window.location.hash, "#open=about&open=log")
      val _ = document.dispatchEvent(new KeyboardEvent("keydown", init))
      assertEquals(window.location.hash, "#open=about")
      val _ = document.dispatchEvent(new KeyboardEvent("keydown", init))
      assertEquals(all(container, Class.WmWindow), Vector.empty)
      assertEquals(window.location.hash, "")
    }

  test("the windows the address names open on load and follow it when it changes"):
    address("open=tasks&open=source%3Asmith2001")
    mounted { (_, container) =>
      assertEquals(all(container, Class.WmTitle).map(_.textContent), Vector("Backlog", "Source"))
      address("open=goals")
      val _ = window.dispatchEvent(new Event("hashchange"))
      assertEquals(all(container, Class.WmTitle).map(_.textContent), Vector("Research goals"))
    }
