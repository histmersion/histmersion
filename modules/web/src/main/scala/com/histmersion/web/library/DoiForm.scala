package com.histmersion
package web.library

import api.kernel.operation.Permission
import api.kernel.style.Class
import api.library.Citekey
import api.library.acquisition.{AcquireOperations, Discovered, Ingested, Requested}
import web.explore.results.Sidebar
import web.kernel.entitlement.Allowed
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Loaded, Request}
import web.windows.WindowKey

import com.raquo.laminar.api.L.*

final class DoiForm(allowed: Allowed[Permission.LibraryWrite], transport: Fetcher, open: WindowKey => Unit):
  private given Allowed[Permission.LibraryWrite] = allowed
  private val request = Request.of(AcquireOperations, AcquireOperations.Ingest, transport)
  private val typed: Var[String] = Var("")

  def element: HtmlElement = div(
    Classes.of(Class.AddForm, Class.DoiPane),
    p(
      Classes.of(Class.DoiIntro),
      "Histmersion looks the work up, fetches a legal open-access copy when there is one and reads its text. " +
        "Without one, the source is added from its record alone; upload the file once you have it."
    ),
    form(
      Classes.of(Class.DoiForm, Class.Toolbar),
      onSubmit.preventDefault --> (_ =>
        MyLibrary
          .present[Discovered.Text](DoiForm.identifier(typed.now()))
          .foreach(id => request.run(DoiForm.asked(id)))
      ),
      label(forId := "doi-input", Classes.of(Class.DoiLabel), "DOI or arXiv id"),
      div(
        Classes.of(Class.BtnGroup),
        input(
          typ := "text",
          Classes.of(Class.Field, Class.DoiInput),
          idAttr := "doi-input",
          autoComplete := "off",
          placeholder := "10.1017/S0003598X00000001",
          spellCheck := false,
          controlled(value <-- typed.signal, onInput.mapToValue --> typed.writer)
        ),
        button(
          typ := "submit",
          Classes.of(Class.Btn, Class.BtnPrimary),
          disabled <-- request.state.map(DoiForm.busy),
          child.text <-- request.state.map(state => if DoiForm.busy(state) then "Adding…" else "Add")
        )
      )
    ),
    child.maybe <-- request.state.map {
      case Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) =>
        Some(
          p(
            Classes.bound(request.state.map(Sidebar.statusClasses)),
            child.text <-- request.state.map(Sidebar.line[Ingested](_ => ""))
          )
        )
      case Loaded.Idle | Loaded.Loading(_) | Loaded.Ready(_) => None
    },
    child.maybe <-- request.state.map {
      case Loaded.Ready(report) => Some(result(report))
      case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => None
    }
  )

  private def result(report: Ingested): HtmlElement =
    val key = Citekey.lift.rewrapped(report.citekey)
    div(
      Classes.of(Class.DoiResult),
      role := "status",
      p(
        strong(if report.created == Ingested.Created(literal = true) then "Added: " else "Already in the library: "),
        a(
          href := ReadingPane.path(key),
          report.title.fold(LibraryPage.written(report.citekey))(LibraryPage.written(_)),
          onClick --> { event =>
            if LibraryLists.plain(event) then
              event.preventDefault()
              open(WindowKey.Source(key))
          }
        )
      ),
      p(
        Classes.of(Class.Muted),
        if report.pdf.isDefined then
          "A legal open-access copy was found; its text is being read (Research › Activity › Background jobs)."
        else "No legal open-access copy was found: the source holds its record only."
      ),
      report.dropIn.map(text => p(Classes.of(Class.Muted), LibraryPage.written(text)))
    )

object DoiForm:
  def identifier(typed: String): String =
    typed.trim.replaceFirst("(?i)^(https?://)?(dx\\.)?doi\\.org/", "").replaceFirst("(?i)^doi:\\s*", "")

  def asked(identifier: Discovered.Text): Requested.Ingest = Requested.Ingest(
    id = identifier,
    citekey = None,
    arxiv = None,
    refetch = None,
    legalOnly = Some(Ingested.LegalOnly(literal = true))
  )

  def busy(state: Loaded[Ingested]): Boolean = state match
    case Loaded.Loading(_)                                                                         => true
    case Loaded.Idle | Loaded.Ready(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => false
