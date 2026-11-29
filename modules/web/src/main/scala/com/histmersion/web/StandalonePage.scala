package com.histmersion
package web

import org.scalajs.dom
import org.scalajs.dom.document

import scala.scalajs.js
import com.histmersion.lint.{tolerated, LintRule}

object StandalonePage:

  def isStandalone: Boolean = Option(document.body).exists(_.hasAttribute("data-page"))

  def init(): Unit =
    Theme.install()
    PageTools.install()
    Preview.install()
    Option(document.getElementById("page-content")).foreach { root =>
      InPage.wire(root)
      InPage.wireShortcut(root)
    }
    val host = document.createElement("div")
    val _ = document.body.appendChild(host)
    val _ = com.raquo.laminar.api.L.render(host, PageBuild.current.element)
    topBar()

  @tolerated(LintRule.RawRequest, "pending G107 (requests through the one Request type)")
  private def topBar(): Unit =
    import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
    Option(document.querySelector("body > .nav")).foreach { nav =>
      ApiClient.config().foreach { ui =>
        PageBuild.current.check(ui.buildId)
        nav.textContent = ""
        nav.classList.add("has-top-bar")
        val _ = com.raquo.laminar.api.L.render(nav, TopBar.element(ui, TopBar.Host.Standalone(PlaceTab.Library)))
        Notices.refresh()
      }
    }
