package com.histmersion.web

import com.histmersion.api.kernel.SessionToken
import com.histmersion.web.kernel.request.{Fetcher, PageBuild}
import com.histmersion.web.kernel.route.Router
import com.histmersion.web.shell.{Route, Shell}
import com.raquo.laminar.api.L.renderOnDomContentLoaded
import org.scalajs.dom.document

@main def histmersionWeb(): Unit =
  val build = PageBuild.of(
    Option(document.querySelector("script[src*='main.js']")).flatMap(script => Option(script.getAttribute("src")))
  )
  val session = Option(document.querySelector(s"meta[name='${SessionToken.meta}']"))
    .flatMap(meta => Option(meta.getAttribute("content")))
    .flatMap(SessionToken.read)
  val shell = Shell(Router[Route], Fetcher.browser(build, session), build)
  renderOnDomContentLoaded(document.querySelector("#app"), shell.element)
