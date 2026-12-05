package com.histmersion.api.kernel

import munit.FunSuite

final class SanitisedSuite extends FunSuite:
  private def clean(text: String): String = Html.sanitised(text).markup

  private def asText(text: String): String =
    text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

  test("a script element is shown as text, its content stays text"):
    assertEquals(clean("<p>a<script>alert(1)</script>b</p>"), "<p>a&lt;script&gt;alert(1)&lt;/script&gt;b</p>")

  test("an allowed element with an event handler is shown as text"):
    assertEquals(
      clean("""<img src="x.png" onerror="alert(1)">"""),
      "&lt;img src=&quot;x.png&quot; onerror=&quot;alert(1)&quot;&gt;"
    )
    assertEquals(
      clean("""<a href="/x" ONCLICK=alert(1)>x</a>"""),
      "&lt;a href=&quot;/x&quot; ONCLICK=alert(1)&gt;x</a>"
    )

  test("a link or image of a refused scheme loses its address and keeps its text"):
    Vector(
      """<a href="javascript:alert(1)">x</a>""",
      """<a href="JaVaScRiPt:alert(1)">x</a>""",
      """<a href="  java&#x09;script:alert(1)">x</a>""",
      """<a href="&#106;avascript:alert(1)">x</a>""",
      """<a href="vbscript:msgbox(1)">x</a>""",
      """<a href="data:text/html,<script>alert(1)</script>">x</a>""",
      """<a href="data:image/png;base64,iVBORw0KGgo=">x</a>"""
    ).foreach(link => assertEquals(clean(link), "<a>x</a>", link))
    assertEquals(clean("""<img src="data:image/svg+xml,<svg onload=alert(1)>" alt="a">"""), """<img alt="a">""")

  test("an image may be an inline base64 raster; an inline SVG or any other type loses its address"):
    assertEquals(
      clean("""<img src="data:image/png;base64,iVBORw0KGgo=" alt="a">"""),
      """<img src="data:image/png;base64,iVBORw0KGgo=" alt="a">"""
    )
    assertEquals(
      clean("""<img src="DATA:image/WEBP;base64,UklGRg==" alt="a">"""),
      """<img src="DATA:image/WEBP;base64,UklGRg==" alt="a">"""
    )
    Vector(
      """<img src="data:image/svg+xml;base64,PHN2Zz4=" alt="a">""",
      """<img src="data&#58;image/svg+xml;base64,PHN2Zz4=" alt="a">""",
      """<img src="data:image/png,<svg onload=alert(1)>" alt="a">""",
      """<img src="data:text/html;base64,PHNjcmlwdD4=" alt="a">"""
    ).foreach(image => assertEquals(clean(image), """<img alt="a">""", image))

  test("a link may open a new tab, always with rel=\"noopener noreferrer\" and its other tokens once each"):
    assertEquals(
      clean("""<a href="https://x.org" target="_blank">x</a>"""),
      """<a href="https://x.org" target="_blank" rel="noopener noreferrer">x</a>"""
    )
    assertEquals(
      clean("""<a rel="opener" TARGET=_BLANK href="/y">y</a>"""),
      """<a target="_blank" href="/y" rel="noopener noreferrer">y</a>"""
    )
    assertEquals(
      clean("""<a href="/x" rel=" NoFollow  opener ugc&#9;nofollow noreferrer " target="_blank">x</a>"""),
      """<a href="/x" target="_blank" rel="nofollow ugc noopener noreferrer">x</a>"""
    )
    assertEquals(
      clean("""<a target="&#95;blank" rel="nofollow" rel="opener">z</a>"""),
      """<a target="_blank" rel="nofollow noopener noreferrer">z</a>"""
    )
    assertEquals(clean("""<a target="_blank" rel>z</a>"""), """<a target="_blank" rel="noopener noreferrer">z</a>""")
    assertEquals(
      clean("""<a target="_blank" rel="x&quot;y">z</a>"""),
      """<a target="_blank" rel="x&quot;y noopener noreferrer">z</a>"""
    )

  test("a link without a target keeps its rel as written; any other target is shown as text"):
    assertEquals(clean("""<a href="/x" rel="opener nofollow">x</a>"""), """<a href="/x" rel="opener nofollow">x</a>""")
    Vector(
      """<a href="/x" target="_top">""",
      """<a href="/x" target="_self">""",
      """<a href="/x" target=" _blank">""",
      """<a href="/x" target="_blank" target="_top">""",
      """<a href="/x" target>""",
      """<img src="/x.png" target="_blank">""",
      """<span target="_blank">"""
    ).foreach(tag => assertEquals(clean(tag), asText(tag), tag))

  test("a named entity the cleaner does not decode stays text in an address, never a colon"):
    assertEquals(
      clean("""<a href="javascript&colon;alert(1)">x</a>"""),
      """<a href="javascript&amp;colon;alert(1)">x</a>"""
    )

  test("web, mail, fragment and relative addresses are kept"):
    Vector(
      """<a href="https://doi.org/10.1/x?a=1&amp;b=2" rel="noopener">d</a>""",
      """<a href="mailto:a@b.org">m</a>""",
      """<a href="#cite-1">[1]</a>""",
      """<img loading="lazy" src="/source/x/assets/f.png" alt="Figure 1" />"""
    ).foreach(markup => assertEquals(clean(markup), markup))

  test("the page's own anchors, tables, code and figure texts survive unchanged"):
    val page =
      """<a class="src-ref" data-ck="cline2014" data-doi="10.1/x" href="/source/cline2014">Cline 2014</a>""" +
        """<sup class="cite-num"><a class="cite-jump" href="#cite-1">[1]</a></sup>""" +
        "<table>\n<thead>\n<tr><th align=\"left\">a</th><th>b</th></tr>\n</thead>\n<tbody>\n" +
        "<tr><td>1</td><td>2</td></tr>\n</tbody>\n</table>\n" +
        "<pre><code class=\"language-scala\">val x = &lt;y&gt;\n</code></pre>\n<blockquote>\n<p>q</p>\n</blockquote>\n" +
        "<details class=\"figtext\"><summary>figure text</summary><div>a<br>b</div></details>\n<hr />\n" +
        "<ol start=\"3\"><li>x</li></ol>"
    assertEquals(clean(page), page)

  test("a tag no browser knows is dropped and its text kept; a comment is dropped"):
    assertEquals(
      clean("<p>Smith <etal>et al.</etal> <jats:italic>x</jats:italic><!-- image --></p>"),
      "<p>Smith et al. x</p>"
    )

  test("a half-open or malformed tag is text"):
    assertEquals(clean("""<img src=x onerror=alert(1)"""), "&lt;img src=x onerror=alert(1)")
    assertEquals(clean("""<a/href="javascript:alert(1)">x</a>"""), """&lt;a/href="javascript:alert(1)">x</a>""")
    assertEquals(clean("a < b > c"), "a &lt; b > c")
    assertEquals(clean("<<script>>"), "&lt;&lt;script&gt;>")

  test("svg, math, iframe, style and form controls are shown as text"):
    Vector(
      "<svg onload=alert(1)>",
      "<math>",
      "<iframe src=\"https://x\">",
      "<style>",
      "<form action=\"/x\">",
      "<input type=\"text\">",
      "<object data=\"x\">",
      "<base href=\"https://x/\">"
    ).foreach(tag => assertEquals(clean(tag), asText(tag), tag))

  test("names and quoting are written in one form; attribute values are escaped again"):
    assertEquals(clean("""<P CLASS='a"b' title=x>t</P>"""), """<p class="a&quot;b" title="x">t</p>""")
    assertEquals(clean("""<span title="&eacute;&#233;&amp;">t</span>"""), """<span title="&eacute;é&amp;">t</span>""")

  test("what the cleaner returns it returns unchanged"):
    Vector(
      """<P CLASS='a"b' title=x>t</P>""",
      """<a href=" java&#x09;script:x">y</a><img src=x onerror=y>""",
      """<a rel="opener" target="_BLANK" href="/y">y</a><img src="data:image/gif;base64,R0lG">""",
      """<a rel="UGC opener nofollow ugc &amp;x &eacute;" target="_blank">y</a>""",
      """<span title="&eacute;&#233;&amp;&lt;">t</span>""",
      "a < b <!-- c --> <etal>d</etal> <script>e</script>"
    ).foreach(markup => assertEquals(clean(clean(markup)), clean(markup), markup))

  test("an address is checked by its scheme; a link may be web or mail, an image web or an inline raster"):
    assertEquals(Href.link(" https://x.org ").map(Href.address), Some("https://x.org"))
    assertEquals(Href.link("mailto:a@b.org").map(Href.address), Some("mailto:a@b.org"))
    assertEquals(Href.link("/relative").map(Href.address), Some("/relative"))
    assertEquals(Href.link("java\tscript:x"), None)
    assertEquals(Href.image("mailto:a@b.org"), None)
    assertEquals(Href.image("data:image/gif;base64,R0lG").map(Href.address), Some("data:image/gif;base64,R0lG"))
    assertEquals(Href.image("data:image/svg+xml;base64,PHN2Zz4="), None)
