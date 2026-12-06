package com.histmersion.domain.library.page

import com.histmersion.api.kernel.Html
import com.histmersion.api.kernel.Html.html
import com.histmersion.api.kernel.style.Class
import com.histmersion.api.kernel.time.Year
import com.histmersion.api.library.Citekey as WireCitekey
import com.histmersion.api.library.findings.Finding as WireFinding
import com.histmersion.api.library.sources.Source as WireSource
import com.histmersion.domain.library.sources.Source
import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.markdown.MarkdownHtml
import com.histmersion.kernel.boundary.text.Show
import com.histmersion.kernel.boundary.text.Show.shown
import io.github.iltotore.iron.constraint.any.Pure
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.regex.{Matcher, Pattern}
import scala.annotation.tailrec
import scala.util.matching.Regex

final case class SourcePage(
    source: WireSource.Detail,
    findings: Vector[WireFinding],
    cites: Vector[Citation],
    citedBy: Vector[Citation],
    text: SourcePage.Text,
    query: Option[SourcePage.Query]
)

object SourcePage:
  enum Text derives CanEqual:
    case Hidden, Missing
    case Shown(scan: Prose)

  enum Full derives CanEqual:
    case Full, SummaryOnly

  enum Shell derives CanEqual:
    case Page, Fragment

  type Query = Query.T
  object Query extends Newtype[String, Pure]:
    extension (query: Query)
      def pattern: Option[Regex] =
        val alternatives = terms(unwrap(query))
          .map(term => Pattern.quote(term).replaceAll("""\s+""", """\\E\\s+\\Q"""))
          .mkString("|")
        Option.when(alternatives.nonEmpty)(s"""(?iu)\\b(?:$alternatives)\\w*""".r)

      def asked: Option[Query] = Some(unwrap(query).trim).filter(_.nonEmpty).map(carry)

    private def operators: Set[String] = Set("or", "and", "not")

    private def terms(written: String): Vector[String] =
      val phrase = """(-?)"([^"]*)"""".r
      val phrases = phrase
        .findAllMatchIn(written)
        .filterNot(found => Option(found.group(1)).exists(_.nonEmpty))
        .flatMap(found => Option(found.group(2)))
        .toVector
      val words = phrase
        .replaceAllIn(written, " ")
        .split("""\s+""")
        .toVector
        .filterNot(_.startsWith("-"))
        .map(_.replaceAll("""^\W+|\W+$""", ""))
      (phrases ++ words)
        .map(_.trim)
        .filter(term => term.nonEmpty && !operators.contains(term.toLowerCase(Locale.ROOT)))
        .distinctBy(_.toLowerCase(Locale.ROOT))
        .sortBy(term => -term.length)

  type Prose = Prose.T
  object Prose extends Newtype[String, Pure]:
    private[page] def of(text: String): Prose = carry(text)

  type Label = Label.T
  object Label extends Newtype[String, Pure]:
    private[page] def of(text: String): Label = carry(text)

  type Address = Address.T
  object Address extends Newtype[String, Pure]:
    def of(citekey: WireCitekey, full: Full, shell: Shell, query: Option[Query]): Address =
      val asked = Vector(
        Option.when(full == Full.Full)("full=true"),
        Option.when(shell == Shell.Fragment)("fragment=true"),
        query.map(text => "q=" + URLEncoder.encode(text.shown, StandardCharsets.UTF_8))
      ).flatten
      carry(
        s"/source/${URLEncoder.encode(citekey.shown, StandardCharsets.UTF_8)}" +
          (if asked.isEmpty then "" else asked.mkString("?", "&", ""))
      )

  enum Chip(private[page] val key: String) derives CanEqual:
    case Topic extends Chip("topic")
    case Place extends Chip("place")
    case Tag extends Chip("tag")
    case Author extends Chip("author")

  object Chip:
    extension (chip: Chip)
      def one[V: Show](value: V): Html =
        val written = value.shown
        val target = s"/#${chip.key}=${segment(written)}"
        html"""<a${Html.classes(Class.Chip)} data-field="${chip.key}" data-value="$written"""" ++
          html""" href="$target">${displayed(written)}</a>"""

      def all[V: Show](values: Vector[V]): Html =
        Html.joined(
          values.map(_.shown.trim).filter(_.nonEmpty).distinct.map(written => chip.one(Label.of(written))),
          html" "
        )

  final case class Rendering(prose: MarkdownHtml, resolver: Source.Doi.Resolver, links: Linked.Lookup)

  def drawn(page: SourcePage, rendering: Rendering): Html =
    val found = page.source
    val byline = Html.joined(
      Vector(
        Chip.Author.all(found.authors),
        html"${found.year.fold("n.d.")(_.shown)}",
        found.venue.filter(_.shown.trim.nonEmpty).fold(Html.empty)(venue => html"${venue.shown}"),
        status(found.status),
        html"${Year.span(start = found.periodStart, end = found.periodEnd)}"
      ).filter(_.markup.nonEmpty),
      dot
    )
    val named = if found.doi.exists(_.shown.nonEmpty) then "DOI" else "Citekey"
    val facets = Vector(
      "Topics" -> Chip.Topic.all(found.topics),
      "Regions" -> Chip.Place.all(found.regions),
      "Tags" -> Chip.Tag.all(found.tags)
    ).collect {
      case (label, chips) if chips.markup.nonEmpty =>
        html"""<p${Html.classes(Class.SrcChips)}><span${Html.classes(Class.Lbl)}>$label</span> $chips</p>"""
    }
    def rendered(markdown: String): Html = prose(markdown, found.citekey, rendering)
    def written(markdown: Option[String]): Option[Html] =
      markdown.map(_.trim).filter(_.nonEmpty).map(rendered)
    val listed =
      if page.findings.isEmpty then Html.empty
      else
        html"""<h2 id="findings">Findings (${page.findings.size.toString})</h2>""" ++
          html"""<ul${Html.classes(Class.Findings)}>${Html.joined(page.findings.map(finding), Html.empty)}</ul>"""
    val body = page.text match
      case Text.Hidden  => Html.empty
      case Text.Missing =>
        html"""<hr><p${Html.classes(Class.Muted)}>No full text is stored for this source.</p>"""
      case Text.Shown(scan) => html"""<hr><div${Html.classes(Class.Reading)}>${rendered(scan.shown)}</div>"""
    val shownText = if page.text == Text.Hidden then Full.SummaryOnly else Full.Full
    Html.joined(
      Vector(
        html"""<h1>${found.title.shown}</h1>""",
        html"""<p${Html.classes(Class.SrcByline)}>$byline</p>""",
        html"""<p${Html.classes(Class.SrcIdent)}><span${Html.classes(Class.Lbl)}>$named</span> """ ++
          html"""${identifier(found, rendering.resolver)}</p>""",
        Html.joined(facets, Html.empty),
        written(found.summary.map(_.shown))
          .fold(Html.empty)(summary => html"""<div${Html.classes(Class.Reading)}>$summary</div>"""),
        written(found.notes.map(_.shown))
          .fold(Html.empty)(notes => html"""<h2>Notes</h2><div${Html.classes(Class.Reading)}>$notes</div>"""),
        listed,
        Citation.both(cites = page.cites, citedBy = page.citedBy, resolver = rendering.resolver),
        toggle(found.citekey, shownText, page.query),
        body
      ),
      Html.empty
    )

  def highlighted(drawn: Html, query: Option[Query]): Html =
    query.flatMap(_.asked).flatMap(_.pattern) match
      case None          => drawn
      case Some(pattern) =>
        val marked = drawn.marked(pattern)
        matches(Matches.of(marked.marks.count)) ++ marked.html

  type Matches = Matches.T
  object Matches extends Newtype[Int, Pure]:
    private[page] def of(count: Int): Matches = carry(count)

    extension (found: Matches)
      def nav: Html =
        val count = unwrap(found)
        if count <= 0 then Html.empty
        else
          val counted = s"${count.toString} ${if count == 1 then "match" else "matches"}"
          html"""<p${Html.classes(Class.Toggle)} data-matches="${count.toString}">$counted · """ ++
            html"""<a href="#hl1">next ▼</a> <span${Html.classes(Class.KbdHint)}>(n)</span></p>"""

  def matches(found: Matches): Html = found.nav

  def toggle(citekey: WireCitekey, full: Full, query: Option[Query]): Html = full match
    case Full.Full =>
      val to = Address.of(citekey, Full.SummaryOnly, Shell.Page, query)
      html"""<p${Html.classes(Class.Toggle)}><a href="${to.shown}">▲ hide full text</a></p>"""
    case Full.SummaryOnly =>
      val to = Address.of(citekey, Full.Full, Shell.Page, query)
      html"""<p${Html.classes(Class.Toggle)}><a href="${to.shown}">▼ show full text (whole paper)</a></p>"""

  def status(status: WireSource.Status): Html =
    val (wire, word, marked) = status match
      case WireSource.Status.Foundational => ("foundational", "Foundational", Class.StFoundational)
      case WireSource.Status.Current      => ("current", "Current", Class.StCurrent)
      case WireSource.Status.Contested    => ("contested", "Contested", Class.StContested)
      case WireSource.Status.Superseded   => ("superseded", "Superseded", Class.StSuperseded)
      case WireSource.Status.Debunked     => ("debunked", "Debunked", Class.StDebunked)
      case WireSource.Status.Retracted    => ("retracted", "Retracted", Class.StRetracted)
      case WireSource.Status.Unassessed   => ("unassessed", "Not assessed", Class.StUnassessed)
    html"""<span${Html.classes(Class.StatusBadge, marked)} title="Status: $word ($wire)">$word</span>"""

  def confidence(confidence: WireFinding.Confidence): Html =
    val ring = Vector("M5 1a4 4 0 1 1 0 8a4 4 0 1 1 0-8z" -> Fill.Outlined)
    val (wire, marked, parts) = confidence match
      case WireFinding.Confidence.High =>
        ("high", Class.ConfHigh, Vector("M5 0.5a4.5 4.5 0 1 1 0 9a4.5 4.5 0 1 1 0-9z" -> Fill.Filled))
      case WireFinding.Confidence.Medium =>
        ("medium", Class.ConfMedium, ring :+ ("M5 5V1A4 4 0 1 1 1 5Z" -> Fill.Filled))
      case WireFinding.Confidence.Low       => ("low", Class.ConfLow, ring :+ ("M5 1A4 4 0 0 1 5 9Z" -> Fill.Filled))
      case WireFinding.Confidence.Contested => ("contested", Class.ConfContested, ring)
    val drawn = Html.joined(
      parts.map((path, fill) =>
        fill match
          case Fill.Filled   => html"""<path d="$path" fill="currentColor"/>"""
          case Fill.Outlined => html"""<path d="$path" fill="none" stroke="currentColor"/>"""
      ),
      Html.empty
    )
    html"""<span${Html.classes(Class.ConfBadge, marked)} title="$wire confidence">""" ++
      html"""<svg${Html.classes(Class.ConfIcon)} width="10" height="10" viewBox="0 0 10 10" aria-hidden="true">""" ++
      html"""$drawn</svg><span>$wire</span></span>"""

  private enum Fill derives CanEqual:
    case Filled, Outlined

  def identifier(source: WireSource.Detail, resolver: Source.Doi.Resolver): Html =
    source.doi.map(_.shown).filter(_.nonEmpty) match
      case Some(doi) => html"""<a${Html.classes(Class.Doi)} href="${resolver.shown + doi}" rel="noopener">$doi</a>"""
      case None      => html"""<code${Html.classes(Class.Citekey)}>${source.citekey.shown}</code>"""

  def readable(source: WireSource.Detail): Label =
    if source.authors.exists(_.shown.trim.nonEmpty) then
      val authors = shortAuthors(source.authors.map(_.shown))
      val year = source.year.fold("n.d.")(_.shown)
      Label.of(if authors.isEmpty then year else s"$authors $year")
    else Label.of(source.title.shown)

  def dangling(label: Label): Html =
    html"""<span${Html.classes(Class.Dangling)} title="unresolved link">${label.shown}</span>"""

  def sourceLink(source: WireSource.Detail, label: Label): Html =
    val citekey = source.citekey.shown
    source.doi.map(_.shown.trim).filter(_.nonEmpty) match
      case Some(doi) =>
        html"""<a${Html.classes(Class.SrcRef)} data-ck="$citekey" data-doi="$doi" """ ++
          html"""href="/source/${segment(citekey)}">${label.shown}</a>"""
      case None =>
        html"""<a${Html.classes(Class.SrcRef)} data-ck="$citekey" href="/source/${segment(citekey)}">""" ++
          html"""${label.shown}</a>"""

  def articleLink(slug: Linked.Slug, label: Label): Html =
    html"""<a${Html.classes(Class.ArtRef)} data-slug="${slug.shown}" href="/article/${segment(slug.shown)}">""" ++
      html"""${label.shown}</a>"""

  def finding(found: WireFinding): Html =
    val region = found.regionName.map(_.shown.trim).filter(_.nonEmpty).map(displayed)
    val where = (found.lat, found.lon) match
      case (Some(latitude), Some(longitude)) =>
        region.fold("")(_ + " ") +
          "(%.2f, %.2f)".formatLocal(Locale.ROOT, latitude.shown.toDouble, longitude.shown.toDouble)
      case _ => region.mkString
    val period = Year.span(start = found.periodStart, end = found.periodEnd)
    val named = found.periodName
      .map(_.shown)
      .filter(name => name.nonEmpty && period.nonEmpty)
      .fold(period)(name => s"$period (${displayed(name)})")
    val meta = Vector(
      found.confidence.fold(Html.empty)(confidence),
      html"$where",
      html"$named",
      found.significance.fold(Html.empty)(significance =>
        html"""<span${Html.classes(Class.Significance)}>${displayed(word(significance))}</span>"""
      )
    ).filter(_.markup.nonEmpty)
    html"""<li${Html.classes(Class.Finding)}><div>${found.claim.shown}</div>""" ++
      (if meta.isEmpty then Html.empty
       else html"""<div${Html.classes(Class.FindingMeta)}>${Html.joined(meta, dot)}</div>""") ++
      html"</li>"

  private def word(significance: WireFinding.Significance): String = significance match
    case WireFinding.Significance.Mention      => "mention"
    case WireFinding.Significance.Discussion   => "discussion"
    case WireFinding.Significance.Analysis     => "analysis"
    case WireFinding.Significance.PrimaryTopic => "primary_topic"

  private def dot: Html = html" · "

  private[page] def displayed(text: String): String = text.replace("_", " ")

  private[page] def segment(text: String): String =
    text.flatMap { char =>
      if (char.isLetterOrDigit && char < 128) || "-._~".contains(char) then char.toString
      else char.toString.getBytes(StandardCharsets.UTF_8).map(byte => f"%%${byte & 0xff}%02X").mkString
    }

  private def surname(author: String): String =
    val trimmed = author.trim
    if trimmed.contains(",") then trimmed.takeWhile(_ != ',').trim
    else trimmed.split("\\s+").lastOption.getOrElse(trimmed)

  private def shortAuthors(authors: Vector[String]): String =
    val named = authors.map(_.trim).filter(_.nonEmpty).map(surname)
    named.headOption.fold("")(first =>
      named.size match
        case 1 => first
        case 2 => named.mkString(" & ")
        case _ => s"$first et al."
    )

  private def prose(markdown: String, citekey: WireCitekey, rendering: Rendering): Html =
    val linked = Linked.rewritten(markdown, rendering.links)
    val figured = toWeb(numbered(fromFigures(linked)), citekey)
    rendering.prose.html(Prose.of(figured))

  private def imageLink: Regex = """!\[([^\]]*)\]\(\s*<?([^)>\s]+)>?(\s+"[^"]*")?\s*\)""".r

  private def figuresTarget: Regex = """^(?:[a-z]+:)?(?:[^?#]*[/\\])?figures[/\\]([^/\\?#]+)$""".r

  private def assets: String = "assets/"

  private def parts(found: Regex.Match): (String, String, String) =
    (Option(found.group(1)).mkString, Option(found.group(2)).mkString, Option(found.group(3)).mkString)

  private def images(markdown: String)(written: (String, String, String) => String): String =
    imageLink.replaceAllIn(markdown, found => Matcher.quoteReplacement(written.tupled(parts(found))))

  private def fromFigures(markdown: String): String =
    images(markdown)((alt, target, title) =>
      figuresTarget.findFirstMatchIn(target).flatMap(found => Option(found.group(1))) match
        case Some(name) =>
          s"![$alt]($assets${safeName(java.net.URLDecoder.decode(name, StandardCharsets.UTF_8))}$title)"
        case None => s"![$alt]($target$title)"
    )

  private def numbered(markdown: String): String =
    @tailrec def loop(found: List[Regex.Match], at: Int, count: Int, out: StringBuilder): String = found match
      case Nil =>
        out.append(markdown.substring(at)).toString
      case first :: rest =>
        val (alt, target, title) = parts(first)
        val label = if alt.trim.nonEmpty then alt else s"Figure ${(count + 1).toString}"
        val _ = out.append(markdown.substring(at, first.start)).append(s"![$label]($target$title)")
        loop(rest, at = first.end, count = count + 1, out = out)
    loop(imageLink.findAllMatchIn(markdown).toList, at = 0, count = 0, out = StringBuilder())

  private def toWeb(markdown: String, citekey: WireCitekey): String =
    val base = s"/source/${URLEncoder.encode(citekey.shown, StandardCharsets.UTF_8).replace("+", "%20")}/assets/"
    images(markdown)((alt, target, title) =>
      if target.startsWith(assets) then s"![$alt]($base${target.drop(assets.length)}$title)"
      else s"![$alt]($target$title)"
    )

  private def safeName(raw: String): String =
    val base = raw.replace('\\', '/').split('/').lastOption.mkString
    val cleaned = base
      .map(char => if char.isLetterOrDigit || char == '.' || char == '_' || char == '-' then char else '-')
      .replaceAll("^-+|-+$", "")
    if cleaned.isEmpty then "image.png" else cleaned
