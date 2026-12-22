package com.histmersion
package web.layout

import api.kernel.style.Class

import com.raquo.laminar.api.L.{div, input, nodeSeqToModifier, p, render, textToTextNode, typ, Signal, Val, Var}
import munit.FunSuite
import org.scalajs.dom.{document, Element, EventTarget, HTMLElement, KeyboardEvent, KeyboardEventInit}

final class MobileChromeSuite extends FunSuite:
  final private class Mounted(val container: Element, val width: Var[PageWidth], val chrome: MobileChrome)

  private def mounted(start: PageWidth, hidden: Signal[Int] = Val(0))(run: Mounted => Unit): Unit =
    val width = Var(start)
    val chrome = MobileChrome(width.signal)
    val container = document.createElement("div")
    val _ = document.body.appendChild(container)
    val root = render(
      container,
      div(
        chrome.binders,
        chrome.bar(input(typ := "search"), Val("1200 BCE – 1150 BCE"), hidden),
        chrome.holding(Drawer.Filters, input(typ := "text"), p("filters")),
        chrome.holding(Drawer.MapTools, p("layers")),
        chrome.scrim,
        chrome.edges
      )
    )
    try run(Mounted(container, width, chrome))
    finally
      val _ = root.unmount()
      val _ = document.body.removeChild(container)

  private def one(container: Element, looks: Class*): HTMLElement =
    container.querySelectorAll(looks.map(look => s".${look.name}").mkString) match
      case found if found.length == 1 =>
        found(0) match
          case element: HTMLElement => element
          case other                => fail(s"not an element: ${other.nodeName}")
      case found => fail(s"expected one ${looks.map(_.name).mkString(".")}, found ${found.length}")

  private def labelled(container: Element, label: String): HTMLElement =
    val buttons = container.querySelectorAll("button")
    Vector
      .tabulate(buttons.length)(buttons(_))
      .collectFirst { case element: HTMLElement if element.getAttribute("aria-label") == label => element }
      .getOrElse(fail(s"No button labelled '$label'"))

  private def has(element: Element, look: Class): Boolean = element.classList.contains(look.name)

  private def timelineShown(container: Element): Boolean = has(container.firstElementChild, Class.TimelineOpen)

  private def escape(target: EventTarget): KeyboardEvent =
    val init = new KeyboardEventInit {}
    init.key = "Escape"
    init.bubbles = true
    init.cancelable = true
    val event = new KeyboardEvent("keydown", init)
    val _ = target.dispatchEvent(event)
    event

  test("a phone starts with the timeline folded away, a tablet with it shown, a wide page always shows it"):
    mounted(PageWidth.Phone) { shown =>
      assert(!timelineShown(shown.container))
      val toggle = labelled(shown.container, "Timeline")
      assertEquals(toggle.getAttribute("aria-expanded"), "false")
      toggle.click()
      assert(timelineShown(shown.container))
      assertEquals(toggle.getAttribute("aria-expanded"), "true")
      assert(toggle.textContent.contains("1200 BCE – 1150 BCE"))
      toggle.click()
      assert(!timelineShown(shown.container))
      shown.width.set(PageWidth.Tablet)
      assert(timelineShown(shown.container))
      shown.width.set(PageWidth.Wide)
      assert(timelineShown(shown.container))
      shown.width.set(PageWidth.Phone)
      assert(!timelineShown(shown.container))
    }

  test("a drawer opens from its button, with the scrim, and one drawer is open at a time"):
    mounted(PageWidth.Phone) { shown =>
      val filters = one(shown.container, Class.Drawer, Class.DrawerFilters)
      val tools = one(shown.container, Class.Drawer, Class.DrawerMaptools)
      val scrim = one(shown.container, Class.DrawerScrim)
      assert(!has(filters, Class.IsOpen) && !has(scrim, Class.IsOn))
      labelled(shown.container, Drawer.Filters.title).click()
      assert(has(filters, Class.IsOpen) && has(scrim, Class.IsOn))
      assertEquals(labelled(shown.container, Drawer.Filters.title).getAttribute("aria-expanded"), "true")
      labelled(shown.container, Drawer.MapTools.title).click()
      assert(!has(filters, Class.IsOpen) && has(tools, Class.IsOpen))
      scrim.click()
      assert(!has(tools, Class.IsOpen) && !has(scrim, Class.IsOn))
      labelled(shown.container, Drawer.MapTools.title).click()
      labelled(shown.container, s"Close ${Drawer.MapTools.title}").click()
      assert(!has(tools, Class.IsOpen))
      labelled(shown.container, Drawer.Filters.title).click()
      labelled(shown.container, Drawer.Filters.title).click()
      assert(!has(filters, Class.IsOpen))
    }

  test("Escape closes an open drawer before anything else sees it, but not while typing in it"):
    mounted(PageWidth.Tablet) { shown =>
      val filters = one(shown.container, Class.Drawer, Class.DrawerFilters)
      val idle = escape(document)
      assert(!idle.defaultPrevented, "with no drawer open Escape is left to the windows")
      labelled(shown.container, Drawer.Filters.title).click()
      val typing = escape(filters.querySelector("input"))
      assert(!typing.defaultPrevented)
      assert(has(filters, Class.IsOpen))
      val closing = escape(document)
      assert(!has(filters, Class.IsOpen), "Escape closes the drawer")
      assert(closing.defaultPrevented, s"cancelable ${closing.cancelable}")
    }

  test("a page grown wide closes the drawer"):
    mounted(PageWidth.Phone) { shown =>
      labelled(shown.container, Drawer.Filters.title).click()
      shown.width.set(PageWidth.Wide)
      assert(!has(one(shown.container, Class.Drawer, Class.DrawerFilters), Class.IsOpen))
    }

  test("the filters button counts the filters the drawer hides"):
    val hidden = Var(0)
    mounted(PageWidth.Phone, hidden.signal) { shown =>
      assertEquals(shown.container.querySelectorAll(s".${Class.MbBadge.name}").length, 0)
      hidden.set(3)
      assertEquals(one(shown.container, Class.MbBadge).textContent, "3")
    }

  test("each edge strip stands at its drawer's side"):
    mounted(PageWidth.Phone) { shown =>
      val strips = shown.container.querySelectorAll(s".${Class.EdgeGrab.name}")
      assertEquals(strips.length, 2)
      assert(has(strips(0), Class.EdgeLeft) && has(strips(1), Class.EdgeRight))
      assertEquals(strips(0).getAttribute("aria-hidden"), "true")
    }

  test("leaving the page closes its drawer"):
    val width = Var(PageWidth.Phone)
    val chrome = MobileChrome(width.signal)
    val container = document.createElement("div")
    val _ = document.body.appendChild(container)
    val root = render(container, div(chrome.binders))
    chrome.open(Drawer.Filters)
    val _ = root.unmount()
    val again = render(container, chrome.holding(Drawer.Filters, p("filters")))
    try assert(!has(one(container, Class.Drawer, Class.DrawerFilters), Class.IsOpen))
    finally
      val _ = again.unmount()
      val _ = document.body.removeChild(container)
