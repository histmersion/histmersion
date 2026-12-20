package com.histmersion
package web.kernel.route

import munit.FunSuite
import org.scalajs.dom.{window, Event}

import scala.scalajs.js.undefined

final class HashStateSuite extends FunSuite:
  final case class Opened(names: Vector[String]) derives CanEqual

  private given Hashed[Opened]:
    def entries(state: Opened): Vector[Hashed.Entry] = state.names.map(name => Hashed.Entry(key = "open", text = name))
    def state(entries: Vector[Hashed.Entry]): Opened = Opened(entries.filter(_.key == "open").map(_.text))

  private def address(fragment: String): Unit =
    val here = window.location.href.takeWhile(_ != '#')
    window.history.replaceState(undefined, "", if fragment.isEmpty then here else s"$here#$fragment")

  test("the state starts from the address's fragment"):
    address("open=about&open=jobs")
    assertEquals(HashState[Opened].now(), Opened(Vector("about", "jobs")))

  test("a change is written into the fragment, and an unchanged state writes nothing"):
    address("")
    val state = HashState[Opened]
    state.update(_ => Opened(Vector("source:a b")))
    assertEquals(window.location.hash, "#open=source%3Aa%20b")
    address("open=elsewhere")
    state.update(identity)
    assertEquals(window.location.hash, "#open=elsewhere")
    state.update(_ => Opened(Vector.empty))
    assertEquals(window.location.hash, "")

  test("a fragment changed by the browser is read back"):
    address("")
    val state = HashState[Opened]
    address("open=log")
    val _ = window.dispatchEvent(new Event("hashchange"))
    assertEquals(state.now(), Opened(Vector("log")))
    address("open=tasks")
    val _ = window.dispatchEvent(new Event("popstate"))
    assertEquals(state.now(), Opened(Vector("tasks")))
