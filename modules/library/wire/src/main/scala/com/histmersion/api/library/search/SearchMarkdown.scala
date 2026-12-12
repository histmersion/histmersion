package com.histmersion
package api.library.search

import api.kernel.Markdown
import api.kernel.time.Year
import kernel.boundary.text.Show.shown

import com.github.plokhotnyuk.jsoniter_scala.core.{writeToString, JsonValueCodec}

object SearchMarkdown:
  def found(answer: Search.Found, verbose: Option[Search.Verbose]): Markdown =
    if Search.Verbose.detailed(verbose) then found(answer)
    else if answer.hits.isEmpty then Markdown.lines(Vector("_No matching sources._"))
    else
      val total = answer.total.number
      val from = answer.offset.number
      val shown = answer.hits.size
      val lines = answer.hits.map { hit =>
        val source = hit.source
        val meta = Vector(
          source.year.fold("n.d.")(_.shown),
          word(source.status),
          Year.span(start = source.periodStart, end = source.periodEnd)
        ).filter(_.nonEmpty).mkString(" · ")
        val reason = hit.why.headOption.fold("")(why => s" — ${why.shown}")
        s"- **${source.citekey.shown}** — ${source.title.shown}  \n  _${meta}_$reason"
      }
      Markdown.lines(
        Vector(
          header(total = total, from = from, shown = shown) + "\n\n" + lines.mkString("\n") +
            footer(total = total, from = from, shown = shown, next = answer.next)
        )
      )

  def found(answer: Search.Found): Markdown =
    if answer.hits.isEmpty then Markdown.lines(Vector("_No matching sources._"))
    else
      val shown = answer.hits.size
      val total = answer.total.number
      val from = answer.offset.number
      Markdown.lines(
        Vector(
          header(total = total, from = from, shown = shown) + "\n\n" + answer.hits.map(hit).mkString("\n") +
            footer(total = total, from = from, shown = shown, next = answer.next)
        )
      )

  def listed(hits: Vector[Search.Listed]): Markdown =
    if hits.isEmpty then Markdown.lines(Vector("_No matching sources._"))
    else
      Markdown.lines(
        Vector(
          s"### ${hits.size.toString} result(s)\n\n${hits.map(source => line(source, Vector.empty)).mkString("\n")}"
        )
      )

  def facets(facets: Vector[Facet], field: Facet.Field): Markdown =
    if facets.isEmpty then Markdown.lines(Vector(s"_No ${field.shown} in the current filter._"))
    else Markdown.lines(Vector(s"### ${field.shown} (${facets.size.toString})\n\n${facets.map(_.line).mkString("\n")}"))

  def facets(facets: Vector[Facet]): Markdown =
    if facets.isEmpty then Markdown.lines(Vector("_No values in the current filter._"))
    else Markdown.lines(Vector(s"### values (${facets.size.toString})\n\n${facets.map(_.line).mkString("\n")}"))

  def spots(page: Spot.Page): Markdown =
    val total = page.total.number
    val from = page.offset.number
    val shown = page.hits.size
    if page.hits.isEmpty then
      val none = "_No findings match that place/time._"
      Markdown.lines(
        Vector(
          if from == 0 then none else s"$none\n\n_offset=${from.toString} is past the end: there are ${total.toString}_"
        )
      )
    else
      val blocks = page.hits
        .groupBy(spot => (spot.citekey.shown, spot.title.shown))
        .toVector
        .sortBy { case ((citekey, _), _) => citekey }
        .map { entry =>
          s"- **${entry._1._1}** — ${entry._1._2}\n${entry._2.map(spotLine).mkString("\n")}"
        }
      Markdown.lines(
        Vector(
          header(total = total, from = from, shown = shown, noun = "finding(s)") + "\n\n" + blocks.mkString("\n") +
            footer(total = total, from = from, shown = shown, next = page.next)
        )
      )

  private def spotLine(spot: Spot): String =
    val located = (spot.lat, spot.lon) match
      case (Some(lat), Some(lon)) => s"${spot.regionName.fold("")(_.shown + " ")}(${lat.shown}, ${lon.shown})"
      case _                      => spot.regionName.fold("")(_.shown)
    val where = Vector(located, Year.span(start = spot.periodStart, end = spot.periodEnd)).filter(_.nonEmpty)
    s"  - ${spot.claim.shown} — _${where.mkString(", ")}_"

  private def header(total: Int, from: Int, shown: Int, noun: String = "source(s)"): String =
    if from == 0 && shown >= total then s"### ${total.max(shown).toString} $noun"
    else s"### ${shown.toString} of ${total.toString} $noun"

  private def footer(total: Int, from: Int, shown: Int, next: Option[Search.Count]): String =
    if (from == 0 && shown >= total) || shown == 0 then ""
    else
      val onward = next.fold("")(offset => s" — next: offset=${offset.shown}")
      val whole = if total <= fullSet then s" — full set: limit=${total.toString}" else ""
      s"\n\n_showing ${(from + 1).toString}–${(from + shown).toString} of ${total.toString}$onward${whole}_"

  private def fullSet: Int = 500

  private def hit(found: Search.Hit): String = line(found.source, found.why) + matched(found.matched)

  private def line(source: Search.Listed, why: Vector[Search.Reason]): String =
    val regions = source.regions.map(_.shown.replace("_", " ")).mkString(", ")
    val meta =
      Vector(source.year.fold("n.d.")(_.shown), word(source.status), regions).filter(_.nonEmpty).mkString(" · ")
    val period = Year.span(start = source.periodStart, end = source.periodEnd)
    val metaLine = if period.nonEmpty then s"$meta · $period" else meta
    val reasons = if why.isEmpty then "" else s"\n  why: ${why.map(_.shown).mkString(" · ")}"
    val summary = source.summary.fold("")(text => s"\n  ${text.shown.trim.take(summaryChars)}")
    s"- **${source.citekey.shown}** — ${source.title.shown}\n  _${metaLine}_$reasons${snippet(source)}$summary"

  private def summaryChars: Int = 240

  private def snippet(source: Search.Listed): String =
    source.snippet.map(_.shown.replaceAll("\\s+", " ").trim).filter(_.nonEmpty) match
      case None       => ""
      case Some(text) =>
        val heading = source.matchedHeading.map(_.shown.trim).filter(_.nonEmpty).fold("")(title => s"_${title}_ — ")
        s"\n  > $heading$text"

  private def matched(found: Vector[Search.Match]): String =
    if found.isEmpty then ""
    else
      val items = found.map { one =>
        val located = (one.lat, one.lon) match
          case (Some(lat), Some(lon)) => s"${one.regionName.fold("")(_.shown + " ")}(${lat.shown}, ${lon.shown})"
          case _                      => one.regionName.fold("")(_.shown)
        val tail =
          Vector(located, Year.span(start = one.periodStart, end = one.periodEnd), one.why.map(_.shown).mkString(", "))
            .filter(_.nonEmpty)
            .mkString(" · ")
        s"\n    - ${one.claim.shown.trim}${if tail.nonEmpty then s"  \n      _${tail}_" else ""}"
      }
      s"\n  matches:${items.mkString}"

  private def word[E](value: E)(using codec: JsonValueCodec[E]): String =
    writeToString(value).stripPrefix("\"").stripSuffix("\"")
