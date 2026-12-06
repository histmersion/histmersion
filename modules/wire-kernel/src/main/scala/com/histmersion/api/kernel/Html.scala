package com.histmersion.api.kernel

import com.histmersion.api.kernel.style.Class
import java.lang.StringBuilder
import java.util.Locale
import scala.annotation.tailrec
import scala.util.matching.Regex

final case class Html private (markup: String) derives CanEqual:
  def ++(next: Html): Html = new Html(markup + next.markup)

  def marked(pattern: Regex): Html.Marked =
    val out = new StringBuilder(markup.length + 32)
    @tailrec def loop(at: Int, count: Int): Int =
      if at >= markup.length then count
      else if markup.charAt(at) == '<' then
        val end = Html.verbatimEnd(markup, at)
        val _ = out.append(markup, at, end)
        loop(at = end, count = count)
      else
        val end = markup.indexOf('<', at) match
          case -1    => markup.length
          case found => found
        loop(at = end, count = Html.marks(markup.substring(at, end), pattern, out, before = count))
    val count = loop(at = 0, count = 0)
    Html.Marked(new Html(out.toString), Html.Marks(count))

object Html:
  final case class Marked(html: Html, marks: Marks)

  final case class Marks(count: Int) derives CanEqual

  private def marks(text: String, pattern: Regex, out: StringBuilder, before: Int): Int =
    @tailrec def loop(at: Int, count: Int): Int =
      if at >= text.length then count
      else
        textEntity.findPrefixMatchOf(text.substring(at)) match
          case Some(entity) =>
            val _ = out.append(entity.matched)
            loop(at = at + entity.matched.length, count = count)
          case None =>
            val end = textEntity.findFirstMatchIn(text.substring(at)).fold(text.length)(found => at + found.start)
            loop(at = end, count = plainMarks(text.substring(at, end), pattern, out, before = count))
    loop(at = 0, count = before)

  private def plainMarks(plain: String, pattern: Regex, out: StringBuilder, before: Int): Int =
    @tailrec def loop(found: List[Regex.Match], last: Int, count: Int): Int = found match
      case Nil =>
        val _ = out.append(plain, last, plain.length)
        count
      case first :: rest if first.start >= last =>
        val _ = out
          .append(plain, last, first.start)
          .append("<mark id=\"hl")
          .append(count + 1)
          .append("\">")
          .append(plain, first.start, first.end)
          .append("</mark>")
        loop(rest, last = first.end, count = count + 1)
      case _ :: rest => loop(rest, last = last, count = count)
    loop(pattern.findAllMatchIn(plain).toList, last = 0, count = before)

  private def textEntity: Regex = """&(?:#\d+|#[xX][0-9a-fA-F]+|[A-Za-z][A-Za-z0-9]{1,31});""".r

  private def verbatimEnd(markup: String, at: Int): Int =
    val close =
      if markup.regionMatches(true, at, "<script", 0, 7) then Some("</script>")
      else if markup.regionMatches(true, at, "<style", 0, 6) then Some("</style>")
      else None
    close match
      case Some(tag) =>
        markup.toLowerCase(Locale.ROOT).indexOf(tag, at) match
          case -1    => markup.length
          case found => found + tag.length
      case None =>
        markup.indexOf('>', at) match
          case -1    => markup.length
          case found => found + 1

  type Splice = String | Html

  val empty: Html = new Html("")

  def joined(parts: Seq[Html], separator: Html): Html = new Html(parts.map(_.markup).mkString(separator.markup))

  def classes(first: Class, rest: Class*): Html = new Html((first +: rest).map(_.name).mkString(" class=\"", " ", "\""))

  def escaped(text: String): String =
    text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;")

  extension (context: StringContext)
    def html(splices: Splice*): Html =
      val rendered = splices.map {
        case markup: Html => markup.markup
        case text: String => escaped(text)
      }
      new Html(context.parts.zipAll(rendered, "", "").map(_ + _).mkString)

  def sanitised(untrusted: String): Html =
    val out = new StringBuilder(untrusted.length + 16)
    @tailrec def loop(at: Int): Unit =
      if at < untrusted.length then
        untrusted.indexOf('<', at) match
          case -1 => val _ = out.append(untrusted, at, untrusted.length)
          case lt =>
            val _ = out.append(untrusted, at, lt)
            loop(markupAt(untrusted, lt, out))
    loop(0)
    new Html(out.toString)

  def allowed: Map[String, Set[String]] =
    Vector(
      "abbr",
      "article",
      "aside",
      "b",
      "bdi",
      "bdo",
      "blockquote",
      "br",
      "caption",
      "cite",
      "code",
      "dd",
      "del",
      "dfn",
      "div",
      "dl",
      "dt",
      "em",
      "figcaption",
      "figure",
      "footer",
      "h1",
      "h2",
      "h3",
      "h4",
      "h5",
      "h6",
      "header",
      "hr",
      "i",
      "ins",
      "kbd",
      "mark",
      "p",
      "pre",
      "q",
      "rp",
      "rt",
      "ruby",
      "s",
      "samp",
      "section",
      "small",
      "span",
      "strong",
      "sub",
      "summary",
      "sup",
      "table",
      "tbody",
      "tfoot",
      "thead",
      "tr",
      "u",
      "ul",
      "var",
      "wbr"
    ).map(_ -> Set.empty[String]).toMap ++ Map(
      "a" -> Set("href", "rel", "target"),
      "img" -> Set("src", "alt", "width", "height", "loading"),
      "ol" -> Set("start", "reversed", "type"),
      "li" -> Set("value"),
      "th" -> Set("align", "colspan", "rowspan", "scope"),
      "td" -> Set("align", "colspan", "rowspan"),
      "col" -> Set("span"),
      "colgroup" -> Set("span"),
      "details" -> Set("open"),
      "time" -> Set("datetime")
    )

  def globalAttributes: Set[String] = Set(
    "class",
    "id",
    "title",
    "lang",
    "dir",
    "role",
    "aria-hidden",
    "aria-label",
    "data-ck",
    "data-doi",
    "data-slug",
    "data-field",
    "data-value",
    "data-matches"
  )

  private def void: Set[String] = Set("br", "hr", "img", "wbr", "col")

  private def refused: Set[String] = Set(
    "address",
    "applet",
    "area",
    "audio",
    "base",
    "basefont",
    "bgsound",
    "big",
    "blink",
    "body",
    "button",
    "canvas",
    "center",
    "data",
    "datalist",
    "dialog",
    "embed",
    "fieldset",
    "font",
    "form",
    "frame",
    "frameset",
    "head",
    "hgroup",
    "html",
    "iframe",
    "image",
    "input",
    "isindex",
    "keygen",
    "label",
    "legend",
    "link",
    "listing",
    "main",
    "map",
    "marquee",
    "math",
    "menu",
    "meta",
    "meter",
    "nav",
    "nobr",
    "noembed",
    "noframes",
    "noscript",
    "object",
    "optgroup",
    "option",
    "output",
    "param",
    "picture",
    "plaintext",
    "portal",
    "progress",
    "script",
    "search",
    "select",
    "slot",
    "source",
    "strike",
    "style",
    "svg",
    "template",
    "textarea",
    "title",
    "track",
    "tt",
    "video",
    "xmp"
  )

  def blankTarget: String = "_blank"

  def noOpener: Vector[String] = Vector("noopener", "noreferrer")

  private def shown(text: String): String =
    val out = new StringBuilder(text.length + 8)
    text.foreach(char => shownChar(char, out))
    out.toString

  private def shownChar(char: Char, out: StringBuilder): Unit =
    val _ = char match
      case '&'   => out.append("&amp;")
      case '<'   => out.append("&lt;")
      case '>'   => out.append("&gt;")
      case '"'   => out.append("&quot;")
      case other => out.append(other)

  private enum Side derives CanEqual:
    case Opening, Closing

  private enum Ending derives CanEqual:
    case Open, SelfClosed

  final private case class Attribute(name: String, value: Option[String])

  final private case class Tag(side: Side, name: String, attributes: Vector[Attribute], ending: Ending, end: Int)

  private def markupAt(text: String, lt: Int, out: StringBuilder): Int =
    if text.startsWith("<!--", lt) then
      text.indexOf("-->", lt + 4) match
        case -1 =>
          val _ = out.append("&lt;")
          lt + 1
        case end => end + 3
    else
      tagAt(text, lt) match
        case None =>
          val _ = out.append("&lt;")
          lt + 1
        case Some(tag) =>
          val raw = text.substring(lt, tag.end)
          val _ = allowed.get(tag.name) match
            case Some(_) if tag.side == Side.Closing              => out.append(s"</${tag.name}>")
            case Some(own) if tag.attributes.forall(kept(own, _)) => out.append(written(tag))
            case Some(_)                                          => out.append(shown(raw))
            case None if refused.contains(tag.name)               => out.append(shown(raw))
            case None                                             => out
          tag.end

  private def blankRel(rel: Option[String]): String =
    val own = rel.toVector
      .flatMap(value => decoded(value).split("[ \t\n\f\r]+").toVector)
      .map(_.toLowerCase(Locale.ROOT))
      .filter(token => token.nonEmpty && token != "opener" && !noOpener.contains(token))
      .distinct
    shown((own ++ noOpener).mkString(" "))

  private def kept(own: Set[String], attribute: Attribute): Boolean =
    (globalAttributes.contains(attribute.name) || own.contains(attribute.name)) &&
      (attribute.name != "target" || attribute.value.exists(value => decoded(value).equalsIgnoreCase(blankTarget)))

  private def written(tag: Tag): String =
    val blank = tag.name == "a" && tag.attributes.exists(_.name == "target")
    val unique = tag.attributes.distinctBy(_.name)
    val kept = unique.filterNot(attribute => blank && attribute.name == "rel").flatMap { attribute =>
      attribute.value match
        case None        => Some(attribute.name)
        case Some(value) =>
          val rewritten = (tag.name, attribute.name) match
            case ("a", "href")   => Href.link(decoded(value)).map(href => shown(Href.address(href)))
            case ("a", "target") => Some(blankTarget)
            case ("img", "src")  => Href.image(decoded(value)).map(href => shown(Href.address(href)))
            case _               => Some(reEscaped(value))
          rewritten.map(text => s"""${attribute.name}="$text"""")
    }
    val forced =
      if blank then Vector(s"""rel="${blankRel(unique.find(_.name == "rel").flatMap(_.value))}"""") else Vector.empty
    val closing = if tag.ending == Ending.SelfClosed && void.contains(tag.name) then " /" else ""
    s"<${tag.name}${(kept ++ forced).map(" " + _).mkString}$closing>"

  private def namedEntities: Map[String, String] =
    Map("amp" -> "&", "lt" -> "<", "gt" -> ">", "quot" -> "\"", "apos" -> "'", "nbsp" -> " ")

  private def entity: Regex = """&(?:#(\d{1,7});?|#[xX]([0-9a-fA-F]{1,6});?|([A-Za-z][A-Za-z0-9]{0,31});)""".r

  private def codePoint(point: Int): String =
    if point == 0 || !Character.isValidCodePoint(point) ||
      (point >= Character.MIN_SURROGATE.toInt && point <= Character.MAX_SURROGATE.toInt)
    then "�"
    else new String(Character.toChars(point))

  private def entityText(found: Regex.Match): String =
    Option(found.group(1))
      .map(decimal => codePoint(decimal.toInt))
      .orElse(Option(found.group(2)).map(hex => codePoint(Integer.parseInt(hex, 16))))
      .orElse(Option(found.group(3)).map(name => namedEntities.getOrElse(name, found.matched)))
      .getOrElse(found.matched)

  private def decoded(value: String): String =
    entity.replaceAllIn(value, found => Regex.quoteReplacement(entityText(found)))

  private def reEscaped(value: String): String =
    val out = new StringBuilder(value.length + 8)
    @tailrec def loop(at: Int): Unit =
      if at < value.length then
        if value.charAt(at) == '&' then
          entity.findPrefixMatchOf(value.substring(at)) match
            case Some(found) =>
              val text = entityText(found)
              if text == found.matched then
                val _ = out.append(found.matched)
              else text.foreach(char => shownChar(char, out))
              loop(at + found.matched.length)
            case None =>
              val _ = out.append("&amp;")
              loop(at + 1)
        else
          shownChar(value.charAt(at), out)
          loop(at + 1)
    loop(0)
    out.toString

  private def space(char: Char): Boolean = char == ' ' || char == '\t' || char == '\n' || char == '\r' || char == '\f'
  private def nameStart(char: Char): Boolean = (char >= 'a' && char <= 'z') || (char >= 'A' && char <= 'Z')
  private def nameChar(char: Char): Boolean =
    nameStart(char) || (char >= '0' && char <= '9') || char == '-' || char == ':'
  private def attributeChar(char: Char): Boolean = nameChar(char) || char == '_' || char == '.'

  private def firstFrom(text: String, from: Int)(found: Char -> Boolean): Int =
    @tailrec def loop(at: Int): Int = if at >= text.length || found(text.charAt(at)) then at else loop(at + 1)
    loop(from)

  private def tagAt(text: String, lt: Int): Option[Tag] =
    val length = text.length
    val side = if lt + 1 < length && text.charAt(lt + 1) == '/' then Side.Closing else Side.Opening
    val start = if side == Side.Closing then lt + 2 else lt + 1
    if start >= length || !nameStart(text.charAt(start)) then None
    else
      val nameEnd = firstFrom(text, start)(char => !nameChar(char))
      val name = text.substring(start, nameEnd).toLowerCase(Locale.ROOT)
      def ends(at: Int, attributes: Vector[Attribute]): Option[Tag] =
        if at < length && text.charAt(at) == '>' then Some(Tag(side, name, attributes, Ending.Open, at + 1))
        else if text.startsWith("/>", at) then Some(Tag(side, name, attributes, Ending.SelfClosed, at + 2))
        else None
      @tailrec def attributes(at: Int, read: Vector[Attribute]): Option[Tag] =
        val next = firstFrom(text, at)(char => !space(char))
        ends(next, read) match
          case found @ Some(_) => found
          case None            =>
            if next >= length || next == at || side == Side.Closing || !attributeChar(text.charAt(next)) then None
            else
              val attributeEnd = firstFrom(text, next)(char => !attributeChar(char))
              val attribute = text.substring(next, attributeEnd).toLowerCase(Locale.ROOT)
              val equals = firstFrom(text, attributeEnd)(char => !space(char))
              if equals >= length || text.charAt(equals) != '=' then
                attributes(attributeEnd, read :+ Attribute(attribute, None))
              else
                valueAt(text, firstFrom(text, equals + 1)(char => !space(char))) match
                  case None                 => None
                  case Some((value, after)) => attributes(after, read :+ Attribute(attribute, Some(value)))
      val after = if nameEnd < length then text.charAt(nameEnd) else ' '
      if nameEnd >= length || !(space(after) || after == '>' || text.startsWith("/>", nameEnd)) then None
      else attributes(nameEnd, Vector.empty)

  private def valueAt(text: String, at: Int): Option[(String, Int)] =
    val length = text.length
    if at >= length then None
    else
      val quote = text.charAt(at)
      if quote == '"' || quote == '\'' then
        text.indexOf(quote, at + 1) match
          case -1    => None
          case close =>
            val next = close + 1
            if next < length && !space(text.charAt(next)) && text.charAt(next) != '>' && !text.startsWith("/>", next)
            then None
            else Some((text.substring(at + 1, close), next))
      else
        val end = firstFrom(text, at)(char => space(char) || "\"'=<>`".indexOf(char.toInt) >= 0)
        if end == at || (end < length && "\"'=<`".indexOf(text.charAt(end).toInt) >= 0) then None
        else Some((text.substring(at, end), end))
