package com.histmersion
package server

import com.histmersion.config.*
import com.histmersion.domain.*
import com.histmersion.api.Html
import com.vladsch.flexmark.html.HtmlRenderer
import com.histmersion.lint.{movesTo, FeaturePlace}
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.Direction, "pending G12 (a domain names only lower places)")
@movesTo(FeaturePlace.UtilCommon)
object MarkdownHtml:

  private val renderer = HtmlRenderer.builder(MarkdownFlavor.options).build()

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def render(md: FullText.Shown.Markdown): Html =
    Html.sanitize(renderer.render(MarkdownFlavor.parser.parse(md.value)))
