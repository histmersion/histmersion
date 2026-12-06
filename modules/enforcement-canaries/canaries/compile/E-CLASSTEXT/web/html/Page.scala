package com.histmersion.web.canary

import com.histmersion.api.kernel.Html
import com.histmersion.api.kernel.Html.html

final class Page:
  def lead(text: String): Html = html"""<p class="lead">$text</p>"""
