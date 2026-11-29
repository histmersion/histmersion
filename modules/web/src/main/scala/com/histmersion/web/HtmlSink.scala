package com.histmersion
package web

import com.histmersion.api.Html
import org.scalajs.dom
import com.histmersion.lint.{tolerated, LintRule}

object HtmlSink:
  def replace(el: dom.Element, html: Html): Unit = el.innerHTML = html.markup

  def append(el: dom.Element, html: Html): Unit = el.insertAdjacentHTML("beforeend", html.markup)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def fragment(html: Html): dom.DocumentFragment =
    val t = dom.document.createElement("template").asInstanceOf[dom.HTMLTemplateElement]
    t.innerHTML = html.markup
    t.content
