package com.histmersion
package web.settings

import api.kernel.operation.{Command, Permission}
import api.settings.{Field, Page, Write, Written}
import web.kernel.entitlement.Entitlements
import web.kernel.request.{Call, Fetcher}
import web.shell.SettingsSection

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import com.raquo.laminar.api.L.{render, HtmlElement}
import munit.FunSuite
import org.scalajs.dom.{document, Element, Event, HTMLButtonElement, HTMLInputElement}

import scala.collection.mutable.ArrayBuffer

final class SettingsSuite extends FunSuite:
  private val writer = Entitlements.of(Vector(Permission.Name("settings.read"), Permission.Name("settings.write")))
  private val reader = Entitlements.of(Vector(Permission.Name("settings.read")))
  private val title = Field.Key("histmersion.ui.title")
  private val fixture = Page(
    file = None,
    exists = Page.Exists(literal = false),
    version = Page.Version("first"),
    sections = Vector(
      Page.Section(
        Field.Section("ui"),
        Field.Doc("Page settings"),
        Vector(
          field(title, Field.Kind.Text, Field.Value("\"Before\"")),
          field(Field.Key("histmersion.ui.limit"), Field.Kind.Number, Field.Value("30")),
          field(Field.Key("histmersion.ui.enabled"), Field.Kind.Flag, Field.Value("false")),
          field(Field.Key("histmersion.ui.tags"), Field.Kind.Items, Field.Value("[\"a\",\"b\"]"))
        )
      )
    ),
    problems = Vector.empty,
    restartable = Page.Restartable(literal = false),
    setupDue = Page.SetupDue(literal = true)
  )

  private def field(key: Field.Key, kind: Field.Kind, default: Field.Value): Field = Field(
    key,
    Field.Section("ui"),
    kind,
    Field.Doc("Described by the server"),
    default = Some(default),
    value = None,
    effective = Some(default),
    Field.Source.Default,
    None,
    None,
    None,
    None,
    resolved = None
  )

  private def mounted(element: HtmlElement)(run: Element => Unit): Unit =
    val container = document.createElement("div")
    val _ = document.body.appendChild(container)
    val root = render(container, element)
    try run(container)
    finally
      val _ = root.unmount()
      val _ = document.body.removeChild(container)

  private def input(container: Element, key: String): HTMLInputElement =
    container.querySelector(s"input[aria-label='$key']") match
      case found: HTMLInputElement => found
      case _                       => fail(s"no input for $key")

  private def button(container: Element, text: String): HTMLButtonElement =
    val listed = container.querySelectorAll("button")
    Vector
      .tabulate(listed.length)(listed(_))
      .collectFirst {
        case found: HTMLButtonElement if found.textContent == text => found
      }
      .getOrElse(fail(s"no button '$text'"))

  private def entered(field: HTMLInputElement, text: String): Unit =
    field.value = text
    val _ = field.dispatchEvent(new Event("input"))

  test("the server's kinds drive controls and undo restores their state"):
    val transport = Fetcher.scripted(_ => Fetcher.Answer.Answered(200, writeToString(fixture)))
    mounted(Settings(transport).element(SettingsSection.General, writer)) { container =>
      assertEquals(input(container, "histmersion.ui.title").value, "Before")
      assertEquals(input(container, "histmersion.ui.limit").getAttribute("inputmode"), "decimal")
      assertEquals(input(container, "histmersion.ui.enabled").`type`, "checkbox")
      assertEquals(input(container, "histmersion.ui.tags").value, "[\"a\",\"b\"]")
      assert(button(container, "Save").disabled)
      entered(input(container, "histmersion.ui.title"), "After")
      assert(!button(container, "Save").disabled)
      button(container, "Undo").click()
      assertEquals(input(container, "histmersion.ui.title").value, "Before")
      assert(button(container, "Save").disabled)
    }

  test("save sends only changed keys with the version and retains a failed draft"):
    val calls = ArrayBuffer.empty[Call]
    val transport = Fetcher.scripted { call =>
      calls += call
      if call.method == Command.Method.Get then Fetcher.Answer.Answered(200, writeToString(fixture))
      else Fetcher.Answer.Unreachable
    }
    mounted(Settings(transport).element(SettingsSection.General, writer)) { container =>
      entered(input(container, "histmersion.ui.title"), "After")
      button(container, "Save").click()
      val sent = calls.filter(_.method == Command.Method.Post).toVector
      assertEquals(sent.size, 1)
      assertEquals(sent.head.path, "/api/settings")
      val write = readFromString[Write](sent.head.body.getOrElse(fail("no body")))
      assertEquals(write.changes.map(_.key), Vector(title))
      assertEquals(write.version, Some(Page.Version("first")))
      assertEquals(write.literalConsent, Write.LiteralConsent(literal = false))
      assertEquals(write.reload, Write.Reload(literal = true))
      assertEquals(input(container, "histmersion.ui.title").value, "After")
      assert(container.textContent.contains("server does not answer"))
    }

  test("a successful save rereads the catalogue and keeps its restart notice"):
    val written = Written(
      Written.File("scratch.conf"),
      changed = Vector(title),
      unchanged = Vector.empty,
      None,
      Page.Version("second"),
      Written.Created(literal = false),
      Vector(Written.RestartNote(title, Field.Restart("restart reason"))),
      Vector.empty,
      None,
      Page.Restartable(literal = false)
    )
    val transport = Fetcher.scripted(call =>
      Fetcher.Answer
        .Answered(200, if call.method == Command.Method.Get then writeToString(fixture) else writeToString(written))
    )
    mounted(Settings(transport).element(SettingsSection.General, writer)) { container =>
      entered(input(container, "histmersion.ui.title"), "After")
      button(container, "Save").click()
      assert(button(container, "Save").disabled)
      assert(container.textContent.contains("Restart needed"))
      assert(container.textContent.contains("restart reason"))
    }

  test("a reader sees values and no write controls"):
    val calls = ArrayBuffer.empty[Call]
    val transport = Fetcher.scripted { call =>
      calls += call
      Fetcher.Answer.Answered(200, writeToString(fixture))
    }
    mounted(Settings(transport).element(SettingsSection.General, reader)) { container =>
      assert(container.textContent.contains("Before"))
      assertEquals(container.querySelectorAll("input").length, 0)
      assert(!container.textContent.contains("Use the default"))
      assert(!container.textContent.contains("Restart server"))
      assert(calls.forall(_.method == Command.Method.Get))
    }

  test("without settings.read no request is made"):
    val calls = ArrayBuffer.empty[Call]
    val transport = Fetcher.scripted { call => calls += call; Fetcher.Answer.Unreachable }
    mounted(Settings(transport).element(SettingsSection.General, Entitlements.none)) { container =>
      assert(container.textContent.contains("not permitted"))
      assertEquals(calls.toVector, Vector.empty)
    }
