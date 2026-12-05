package com.histmersion.api.library.search

import com.github.plokhotnyuk.jsoniter_scala.core.{writeToString, JsonValueCodec}
import com.histmersion.api.kernel.Markdown
import com.histmersion.api.kernel.time.Year
import com.histmersion.kernel.boundary.text.Show.shown

object SearchMarkdown:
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

  private def header(total: Int, from: Int, shown: Int): String =
    if from == 0 && shown >= total then s"### ${total.max(shown).toString} source(s)"
    else s"### ${shown.toString} of ${total.toString} source(s)"

  private def footer(total: Int, from: Int, shown: Int, next: Option[Search.Count]): String =
    if from == 0 && shown >= total then ""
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
