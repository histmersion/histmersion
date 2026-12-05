package com.histmersion.web.kernel.markup

import com.histmersion.api.kernel.Html
import com.raquo.laminar.api.L.{enrichSource, inContext, HtmlElement, Modifier, Signal}

final class HtmlSink(markup: Signal[Html]):
  def bound: Modifier[HtmlElement] =
    inContext(element => markup --> (shown => element.ref.innerHTML = shown.markup))
