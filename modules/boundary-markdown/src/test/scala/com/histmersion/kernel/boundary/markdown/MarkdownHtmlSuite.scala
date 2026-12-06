package com.histmersion.kernel.boundary.markdown

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

final class MarkdownHtmlSuite extends FunSuite:
  import MarkdownHtmlSuite.*

  private val flavoured = MarkdownHtml.tables

  private def rendered(markdown: String): String = flavoured.html(Prose.of(markdown)).markup

  test("a table renders as master's pages rendered it"):
    assertEquals(
      rendered("| a | b |\n|---|---|\n| 1 | 2 |"),
      "<table>\n<thead>\n<tr><th>a</th><th>b</th></tr>\n</thead>\n<tbody>\n<tr><td>1</td><td>2</td></tr>\n</tbody>\n" +
        "</table>\n"
    )

  test("a row short of cells is filled, one with too many is cut, and no cell spans columns"):
    assertEquals(
      rendered("| a | b |\n|---|---|\n| 1 |\n| 1 | 2 | 3 |\n| x || y |"),
      "<table>\n<thead>\n<tr><th>a</th><th>b</th></tr>\n</thead>\n<tbody>\n<tr><td>1</td><td></td></tr>\n" +
        "<tr><td>1</td><td>2</td></tr>\n<tr><td>x</td><td></td></tr>\n</tbody>\n</table>\n"
    )

  test("inline markup the allow-list keeps stays; a script is shown as text"):
    assertEquals(
      rendered("A <b>bold</b> & \"quoted\" word <script>alert(1)</script>."),
      "<p>A <b>bold</b> &amp; &quot;quoted&quot; word &lt;script&gt;alert(1)&lt;/script&gt;.</p>\n"
    )

  test("an address outside the allowed schemes never reaches the page; a web address does"):
    assertEquals(rendered("[x](javascript:alert(1))"), "<p>x</p>\n")
    assertEquals(
      rendered("Notes with a [link](https://example.org/?a=1&b=2) and an ![image](https://example.org/i.png)."),
      "<p>Notes with a <a href=\"https://example.org/?a=1&amp;b=2\">link</a> and an " +
        "<img loading=\"lazy\" src=\"https://example.org/i.png\" alt=\"image\" />.</p>\n"
    )

  test("every image loads lazily, one that says how it loads keeps its own"):
    assertEquals(
      rendered("![a](/x.png) <img loading=\"eager\" src=\"/y.png\"> <IMG SRC='/z.png'>"),
      "<p><img loading=\"lazy\" src=\"/x.png\" alt=\"a\" /> <img loading=\"eager\" src=\"/y.png\"> " +
        "<img loading=\"lazy\" src=\"/z.png\"></p>\n"
    )

object MarkdownHtmlSuite:
  type Prose = Prose.T
  object Prose extends Newtype[String, Pure]:
    def of(text: String): Prose = carry(text)
