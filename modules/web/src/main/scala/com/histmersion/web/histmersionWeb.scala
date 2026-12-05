package com.histmersion.web

import com.histmersion.web.kernel.request.Fetcher
import com.histmersion.web.kernel.route.Router
import com.histmersion.web.shell.{Route, Shell}
import com.raquo.laminar.api.L.renderOnDomContentLoaded
import org.scalajs.dom.document

@main def histmersionWeb(): Unit =
  val shell = Shell(Router[Route], Fetcher.browser)
  renderOnDomContentLoaded(document.querySelector("#app"), shell.element)
