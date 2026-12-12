package com.histmersion.web.canary

import org.scalajs.dom.Element

final class Markup(elements: List[Element]):
  def shown: List[String] = elements.map(element => element.innerHTML)
