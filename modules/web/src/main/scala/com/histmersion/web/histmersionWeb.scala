package com.histmersion
package web

import api.kernel.SessionToken
import web.kernel.request.{Fetcher, PageBuild}
import web.kernel.route.{HashState, Router}
import web.shell.{Route, Shell}
import web.windows.UiState

import com.raquo.laminar.api.L.renderOnDomContentLoaded
import org.scalajs.dom.document

@main def histmersionWeb(): Unit =
  val build = PageBuild.of(
    Option(document.querySelector("script[src*='main.js']")).flatMap(script => Option(script.getAttribute("src")))
  )
  val session = Option(document.querySelector(s"meta[name='${SessionToken.meta}']"))
    .flatMap(meta => Option(meta.getAttribute("content")))
    .flatMap(SessionToken.read)
  val shell = Shell(Router[Route], HashState[UiState], Fetcher.browser(build, session), build)
  renderOnDomContentLoaded(document.querySelector("#app"), shell.element)
