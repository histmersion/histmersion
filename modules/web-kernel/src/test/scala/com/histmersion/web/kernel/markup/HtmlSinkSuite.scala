package com.histmersion.web.kernel.markup

import com.histmersion.api.kernel.Html
import com.histmersion.api.kernel.Html.html
import com.raquo.laminar.api.L.{div, render, Var}
import munit.FunSuite
import org.scalajs.dom.document

final class HtmlSinkSuite extends FunSuite:
  test("an Html value reaches the element as markup, its text escaped, and follows the signal"):
    val shown = Var(html"<b>${"<script>x</script>"}</b>")
    val container = document.createElement("div")
    val _ = document.body.appendChild(container)
    val element = div(HtmlSink(shown.signal).bound)
    val root = render(container, element)
    assertEquals(element.ref.innerHTML, "<b>&lt;script&gt;x&lt;/script&gt;</b>")
    shown.set(Html.empty)
    assertEquals(element.ref.innerHTML, "")
    val _ = root.unmount()
    val _ = document.body.removeChild(container)
