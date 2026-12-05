package com.histmersion.api.kernel

import com.histmersion.api.kernel.Html.html
import com.histmersion.api.kernel.style.Class
import munit.FunSuite

final class HtmlClassesSuite extends FunSuite:
  test("the classes splice as one class attribute, by their stylesheet names in order"):
    assertEquals(Html.classes(Class.Chip).markup, " class=\"chip\"")
    assertEquals(
      html"<span${Html.classes(Class.StatusBadge, Class.StCurrent)}>x</span>".markup,
      "<span class=\"status-badge st-current\">x</span>"
    )
