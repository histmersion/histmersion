package com.histmersion
package web.graph

import api.kernel.operation.Permission
import api.library.Citekey
import api.library.sources.Source
import web.kernel.entitlement.Entitlements
import web.kernel.request.Fetcher

import com.raquo.laminar.api.L.*
import munit.FunSuite
import org.scalajs.dom.document

final class GraphPanelSuite extends FunSuite:
  test("an edgeless graph shows master's empty state without starting a canvas simulation"):
    val allowed = Entitlements
      .of(Vector(Permission.Name("library.read")))
      .allowed[Permission.LibraryRead]
      .getOrElse(fail("no library permission"))
    val calls = Var(List.empty[String])
    val title = Var(Option.empty[Source.Title])
    val transport = Fetcher.scripted { call =>
      calls.update(_ :+ call.path)
      Fetcher.Answer.Answered(
        200,
        """{"root":"fixture-source","depth":2,"nodes":[{"id":"fixture-source","title":"Fixture title","depth":0}],"links":[]}"""
      )
    }
    val container = document.createElement("div")
    val _ = document.body.appendChild(container)
    val root = render(
      container,
      GraphPanel.element(Citekey("fixture-source"), transport, _ => (), value => title.set(Some(value)))(using allowed)
    )
    try
      assertEquals(calls.now(), List("/api/graph/fixture-source"))
      assertEquals(title.now(), Some(Source.Title("Fixture title")))
      assert(container.textContent.contains("no citation edges between stored sources"))
      assertEquals(container.querySelectorAll("canvas").length, 0)
    finally
      val _ = root.unmount()
      val _ = document.body.removeChild(container)
