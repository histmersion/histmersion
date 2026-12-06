package com.histmersion.kernel.boundary.markdown

import com.histmersion.api.kernel.Html
import com.histmersion.kernel.Newtype
import com.vladsch.flexmark.ext.tables.TablesExtension
import com.vladsch.flexmark.html.HtmlRenderer
import com.vladsch.flexmark.parser.Parser
import com.vladsch.flexmark.util.data.MutableDataSet
import java.lang.Boolean as Flag
import java.util.List as JavaList
import java.util.regex.Matcher
import scala.util.matching.Regex

final class MarkdownHtml private (parser: Parser, renderer: HtmlRenderer):
  def html[M, C](markdown: M)(using text: Newtype.Lift[M, String, C]): Html =
    val clean = Html.sanitised(renderer.render(parser.parse(text.raw(markdown)))).markup
    Html.sanitised(
      MarkdownHtml.bareImage.replaceAllIn(clean, _ => Matcher.quoteReplacement("""<img loading="lazy" """))
    )

object MarkdownHtml:
  private def bareImage: Regex = """<img(?![^>]*\bloading=)\s""".r

  def tables: MarkdownHtml =
    val options = MutableDataSet()
    val _ = options.set(Parser.EXTENSIONS, JavaList.of(TablesExtension.create()))
    val _ = options.set(TablesExtension.COLUMN_SPANS, Flag.FALSE)
    val _ = options.set(TablesExtension.APPEND_MISSING_COLUMNS, Flag.TRUE)
    val _ = options.set(TablesExtension.DISCARD_EXTRA_COLUMNS, Flag.TRUE)
    val _ = options.set(TablesExtension.HEADER_SEPARATOR_COLUMN_MATCH, Flag.TRUE)
    val chosen = options.toImmutable
    MarkdownHtml(Parser.builder(chosen).build(), HtmlRenderer.builder(chosen).build())
