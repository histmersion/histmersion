package com.histmersion
package web.canary

import api.kernel.Html
import api.kernel.Html.html

final class Page:
  def lead(text: String): Html = html"""<p class="lead">$text</p>"""
