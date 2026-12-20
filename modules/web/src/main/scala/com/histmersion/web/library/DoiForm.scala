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
  private val identifier: Var[Option[Discovered.Text]] = Var(None)

  def element: HtmlElement = sectionTag(
    Classes.of(Class.LibraryEditor),
    h2("Add by DOI or arXiv id"),
    p(
      "Look up a work and fetch a legal open-access copy when one is available. Without a legal copy, its record is added so you can upload the file later."
    ),
    form(
      Classes.of(Class.Toolbar),
      label(
        "DOI or arXiv id",
        input(
          Classes.of(Class.Field),
          autoComplete := "off",
          onInput.mapToValue --> (raw => identifier.set(MyLibrary.present[Discovered.Text](raw)))
        )
      ),
      button(
        Classes.of(Class.Btn),
        typ := "submit",
        "Add",
        disabled <-- identifier.signal.combineWith(request.state).map((id, state) => id.isEmpty || DoiForm.busy(state))
      ),
      onSubmit.preventDefault --> (_ => identifier.now().foreach(id => request.run(DoiForm.asked(id))))
    ),
    p(
      Classes.bound(request.state.map(Sidebar.statusClasses)),
      child.text <-- request.state.map(Sidebar.line[Ingested](_ => ""))
    ),
    child <-- request.state.map(_.shown.fold(div()) { report =>
      val key = Citekey.lift.rewrapped(report.citekey)
      div(
        role := "status",
        h3(if report.created == Ingested.Created(literal = true) then "Added" else "Already in the library"),
        button(
          Classes.of(Class.Btn),
          report.title.fold(LibraryPage.written(report.citekey))(LibraryPage.written(_)),
          onClick --> (_ => open(WindowKey.Source(key)))
        ),
        p(if report.pdf.isDefined then "A legal copy was found; its text is being read."
        else "No legal copy was found. The source holds its record only."),
        report.dropIn.map(text => p(LibraryPage.written(text))),
        ul(report.steps.map(step => li(LibraryPage.written(step.step), " · ", LibraryPage.written(step.detail))))
      )
    })
  )

object DoiForm:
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
