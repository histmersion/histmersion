package com.histmersion
package web.library

import api.kernel.operation.Permission
import api.library.acquisition.{Discovered, Ingested, Requested}
import web.kernel.entitlement.Entitlements
import web.kernel.request.{Call, Fetcher, Loaded}

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import com.raquo.laminar.api.L.render
import munit.FunSuite
import org.scalajs.dom.{document, Event, HTMLInputElement}

final class DoiFormSuite extends FunSuite:
  test("DOI and arXiv inputs use the human ingest operation with the legal-only chain"):
    val calls = Vector.newBuilder[Call]
    val answer = Ingested(
      None,
      Discovered.Citekey("new-source"),
      Ingested.Created(literal = true),
      None,
      dropIn = None,
      Discovered.Count(0),
      None,
      Vector.empty,
      title = Some(Discovered.Text("The added work"))
    )
    val transport = Fetcher.scripted { call => calls += call; Fetcher.Answer.Answered(200, writeToString(answer)) }
    val allowed = Entitlements.of(Vector(Permission.Name("library.write"))).allowed[Permission.LibraryWrite].get
    val container = document.createElement("div")
    val _ = document.body.appendChild(container)
    val root = render(container, DoiForm(allowed, transport, _ => ()).element)
    try
      container.querySelector("input") match
        case input: HTMLInputElement =>
          input.value = "arxiv:2101.01234"; val _ = input.dispatchEvent(new Event("input"))
        case _ => fail("No DOI input")
      val _ = container.querySelector("form").dispatchEvent(new Event("submit"))
      val call = calls.result().last
      assertEquals(call.path, "/api/acquire/ingest")
      val asked = readFromString[Requested.Ingest](call.body.get)
      assertEquals(asked.id, Discovered.Text("arxiv:2101.01234"))
      assertEquals(asked.legalOnly, Some(Ingested.LegalOnly(literal = true)))
      assert(container.textContent.contains("The added work"))
    finally
      val _ = root.unmount()
      val _ = document.body.removeChild(container)

  test("identifier interpretation belongs to the server and ingest always starts legal-only"):
    val text = Discovered.Text("a DOI or arXiv identifier")
    val asked = DoiForm.asked(text)
    assertEquals(asked.id, text)
    assertEquals(asked.legalOnly, Some(Ingested.LegalOnly(literal = true)))
    assertEquals(asked.refetch, None)

  test("only the loading state disables a new submission"):
    assert(DoiForm.busy(Loaded.Loading(None)))
    assert(!DoiForm.busy(Loaded.Idle))
    assert(!DoiForm.busy(Loaded.Garbled))
