package com.histmersion.web.canary

import org.scalajs.dom.Element

final class Markup(element: Element):
  def shown: String = element.innerHTML
