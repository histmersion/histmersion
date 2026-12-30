package com.histmersion
package web.library

import api.kernel.operation.Permission
import api.library.acquisition.Worklist
import api.settings.instance.UiConfig
import web.explore.Delay
import web.kernel.entitlement.Entitlements
import web.kernel.request.Fetcher

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import com.raquo.laminar.api.L.render
import munit.FunSuite
import org.scalajs.dom.{document, HTMLInputElement}

final class UploadFormSuite extends FunSuite:
  private val wanted = Worklist(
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

  test("an upload opened for an acquisition item starts filled from it"):
    val listed = Worklist.Listed(Worklist.Name("acquire"), Vector(wanted), Vector.empty, Vector.empty, None)
    val transport = Fetcher.scripted(_ => Fetcher.Answer.Answered(200, writeToString(listed)))
    val held = Entitlements.of(Vector(Permission.Name("library.read"), Permission.Name("library.write")))
    val allowed = held.allowed[Permission.LibraryWrite].get
    val form =
      UploadForm(allowed, held, transport, _ => (), Delay.configured(UiConfig.Millis(200)), Some(Worklist.Id(7)))
    val container = document.createElement("div")
    val _ = document.body.appendChild(container)
    val root = render(container, form.element)
    try
      val options = container.querySelectorAll("datalist option").length
      assertEquals(options, 1)
      assert(container.textContent.contains("For acquisition item 7"), container.textContent.take(300))
      val listedInputs = container.querySelectorAll("input[type=text]")
      val values = Vector.tabulate(listedInputs.length)(listedInputs(_)).collect { case input: HTMLInputElement =>
        input.value
      }
      assert(values.contains("A wanted source"), values.toString)
    finally
      val _ = root.unmount()
      val _ = document.body.removeChild(container)
