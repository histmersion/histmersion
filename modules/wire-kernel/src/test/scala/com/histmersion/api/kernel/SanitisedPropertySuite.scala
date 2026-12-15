package com.histmersion
package api.kernel

import munit.FunSuite

import java.util.{Locale, Random}

import scala.util.matching.Regex

final class SanitisedPropertySuite extends FunSuite:
  private def cases: Int = 1000

  private def safe: Set[String] = Html.allowed.keySet

  private val tag: Regex = """<(/?)([a-z][a-z0-9]*)((?: [a-z][a-z0-9:-]*(?:="[^"<>]*")?)*)( /)?>""".r
  private val attribute: Regex = """ ([a-z][a-z0-9:-]*)(?:="([^"<>]*)")?""".r
  private val rasterImage: Regex = """data:image/(png|jpeg|gif|webp);base64,[a-z0-9+/]+={0,2}""".r

  private def decode(value: String): String =
    """&(?:#(\d+);?|#[xX]([0-9a-fA-F]+);?|(amp|lt|gt|quot|apos);)""".r.replaceAllIn(
      value,
      found =>
        Regex.quoteReplacement(
          Option(found.group(1))
            .map(decimal => new String(Character.toChars(decimal.toInt.min(Character.MAX_CODE_POINT))))
            .orElse(
              Option(found.group(2))
                .map(hex => new String(Character.toChars(Integer.parseInt(hex, 16).min(Character.MAX_CODE_POINT))))
            )
            .getOrElse(Map("amp" -> "&", "lt" -> "<", "gt" -> ">", "quot" -> "\"", "apos" -> "'")(found.group(3)))
        )
    )

  private def read(value: String): String =
    decode(value)
      .filterNot(char => char == '\t' || char == '\n' || char == '\r')
      .dropWhile(_ <= ' ')
      .toLowerCase(Locale.ROOT)

  private def scriptAddress(element: String, name: String, value: String): Boolean =
    val address = read(value)
    Vector("javascript:", "vbscript:").exists(address.startsWith) ||
    (address.startsWith("data:") && !(element == "img" && name == "src" && rasterImage.matches(address)))

  private def violations(out: String): Vector[String] =
    out.indices.filter(out.charAt(_) == '<').toVector.flatMap { at =>
      tag.findPrefixMatchOf(out.substring(at)) match
        case None        => Vector(s"a `<` at $at opens no canonical tag: ${out.substring(at).take(40)}")
        case Some(found) =>
          val name = found.group(2)
          val attributes =
            attribute.findAllMatchIn(found.group(3)).map(each => each.group(1) -> Option(each.group(2))).toVector
          val relTokens = attributes
            .collectFirst { case ("rel", Some(value)) => read(value).split(' ').toVector }
            .getOrElse(Vector.empty)
          (if safe.contains(name) then Vector.empty else Vector(s"the element <$name>")) ++
            attributes.collect {
              case (each, _) if each.startsWith("on")                      => s"the event handler $each"
              case (each, _) if Set("style", "srcdoc", "formaction")(each) => s"the attribute $each"
              case (each, Some(value))
                  if (each == "href" || each == "src") && scriptAddress(element = name, name = each, value = value) =>
                s"the address $value"
              case ("target", value) if name != "a" || !value.map(read).contains("_blank") =>
                value.fold("the target without a value")(text => s"the target $text")
              case ("target", _) if !Set("noopener", "noreferrer").subsetOf(relTokens.toSet) =>
                "a new tab without noopener noreferrer"
              case ("target", _) if relTokens.contains("opener")              => "a new tab with opener"
              case ("target", _) if relTokens.distinct.size != relTokens.size => "a repeated rel token"
            }
    }

  private def textChars: Vector[Char] = "abc xyz 0123 &;:/=\"'>.\n\t#é".toVector

  private def pieces: Vector[String] = Vector(
    "<script>alert(1)</script>",
    "<SCRIPT SRC=//x.example/a.js></SCRIPT>",
    "<script",
    """<img src=x onerror=alert(1)>""",
    """<img src="x" onerror="alert(1)">""",
    """<IMG SRC="javascript:alert(1)">""",
    """<img src="data:image/svg+xml,<svg onload=alert(1)>">""",
    """<img src="data&#58;image/svg+xml;base64,PHN2Zz4=">""",
    """<img src="data:image/png;base64,AA&#x0A;AA">""",
    """<img src="data:image/png;base64,iVBORw0KGgo=">""",
    """<img src=data:image/gif;base64,R0lGODlh>""",
    """<a href="data:image/png;base64,iVBORw0KGgo=">""",
    """<a href="/ok" target="_blank">""",
    """<a href="/ok" target=_BLANK rel="opener">""",
    """<a href="/ok" rel="NoFollow noopener nofollow OPENER ugc" target="_blank">""",
    """<a href="/ok" target="_blank" rel="noreferrer&#9;noreferrer">""",
    """<a href="/ok" target="_blank" rel="ugc" rel="opener">""",
    """<a href="/ok" target="_top">""",
    """<a href="/ok" target>""",
    """<span target="_blank">""",
    """<a href="java&#x09;script:x">""",
    """<a href="&#x6A;avascript:x">""",
    """<a href="&#0000106avascript:x">""",
    """<a href=javascript:alert(1)>""",
    """<a href="java
script:x">""",
    """<a/href="javascript:x">""",
    """<div onclick="x">""",
    """<p style="x">""",
    "<svg><script>alert(1)</script></svg>",
    """<iframe srcdoc="<script>x</script>">""",
    """<form action="javascript:x"><button formaction="javascript:x">""",
    """<details open ontoggle=x>""",
    "<!-- <script>x</script> -->",
    "<!--",
    "-->",
    "<![CDATA[<script>x</script>]]>",
    "<scr<script>ipt>alert(1)</scr</script>ipt>",
    "<<script>>",
    "<a b=\"c\"d>",
    "<a b=`c`>",
    """<a class="src-ref" data-ck="x" href="/source/x">X</a>""",
    "<table><tr><td>1</td></tr></table>",
    "<etal>",
    "&#60;script&#62;",
    "&",
    "<",
    ">",
    "\"",
    "=",
    "text",
    "<b>",
    "</b>",
    "<span title=\"a onerror=b\">",
    "<br/>"
  )

  private def hostile(random: Random): String =
    Vector
      .fill(1 + random.nextInt(12)) {
        if random.nextInt(5) == 0 then textChars(random.nextInt(textChars.length)).toString
        else pieces(random.nextInt(pieces.length))
      }
      .mkString

  test("random hostile markup never comes out with a script, an event handler or a script address"):
    (1 to cases).foreach { seed =>
      val in = hostile(Random(seed))
      val out = Html.sanitised(in).markup
      violations(out).foreach(found => fail(s"seed $seed: $found\ninput:  $in\noutput: $out"))
    }

  test("the cleaner is idempotent, and text with no `<` passes unchanged"):
    (1 to cases).foreach { seed =>
      val once = Html.sanitised(hostile(Random(seed))).markup
      assertEquals(Html.sanitised(once).markup, once, s"seed $seed")
      val random = Random(seed)
      val text = Vector.fill(random.nextInt(60))(textChars(random.nextInt(textChars.length))).mkString
      assertEquals(Html.sanitised(text).markup, text, s"seed $seed")
    }

  test("the reader of this suite finds what it looks for"):
    assert(violations("<script>x</script>").nonEmpty)
    assert(violations("""<img src="x" onerror="y">""").nonEmpty)
    assert(violations("""<a href="&#106;avascript:x">""").nonEmpty)
    assert(violations("a <b").nonEmpty)
    assert(violations("""<a href="/x" target="_blank" rel="noopener">""").nonEmpty)
    assertEquals(violations("""<a href="/x" target="_blank" rel="nofollow noopener noreferrer">"""), Vector.empty)
    assertEquals(violations("""<img src="data:image/png;base64,AAAA">"""), Vector.empty)
