package com.histmersion
package api.research.articles

import api.kernel.Markdown
import api.kernel.time.Year
import api.library.search.Search
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given
import kernel.boundary.text.Show.shown

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

import scala.math.max

final case class Listing(
    articles: Vector[Listing.Row],
    kinds: Vector[Listing.Tally],
    next: Option[Listing.Count],
    offset: Listing.Count,
    total: Listing.Count
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object Listing:
  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    def of(rows: Vector[?]): Count = carry(rows.size)

    def next(page: Page): Option[Count] =
      Option.when(unwrap(page.shown) > 0 && unwrap(page.offset) + unwrap(page.shown) < unwrap(page.total))(
        carry(unwrap(page.offset) + unwrap(page.shown))
      )

    private def whole(page: Page): Boolean = unwrap(page.offset) == 0 && unwrap(page.shown) >= unwrap(page.total)

    private[articles] def header(page: Page): String =
      if whole(page) then s"### ${max(unwrap(page.total), unwrap(page.shown)).toString} article(s)"
      else s"### ${unwrap(page.shown).toString} of ${unwrap(page.total).toString} article(s)"

    private[articles] def footer(page: Page): String =
      if whole(page) || unwrap(page.shown) == 0 then ""
      else
        val following = next(page).fold("")(found => s" — next: offset=${unwrap(found).toString}")
        val total = unwrap(page.total)
        val full = if total <= fullSet then s" — full set: limit=${total.toString}" else ""
        val first = unwrap(page.offset) + 1
        val last = unwrap(page.offset) + unwrap(page.shown)
        s"\n\n_showing ${first.toString}–${last.toString} of ${total.toString}$following${full}_"

    private[articles] def past(page: Page): String =
      if unwrap(page.offset) == 0 then ""
      else s"\n\n_offset=${unwrap(page.offset).toString} is past the end: there are ${unwrap(page.total).toString}_"

    private def fullSet: Int = 500

  final case class Page(offset: Count, shown: Count, total: Count)

  type Text = Text.T
  object Text extends Newtype[String, Pure]

  type Goal = Goal.T
  object Goal extends Newtype[String, Pure]

  final case class Row(
      slug: Slug,
      title: Article.Title,
      kind: Article.Kind,
      summary: Option[Article.Summary],
      tags: Vector[Article.Tag],
      regions: Vector[Article.Region],
      periodStart: Option[Year],
      periodEnd: Option[Year],
      updatedAt: Article.At,
      review: Review.Badge
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Tally(kind: Article.Kind, count: Count) derives KindlingsJsonValueCodec, KindlingsSchema

  final case class Asked(sources: Search.Asked, kind: Option[Article.Kind], text: Option[Text], goal: Option[Goal])

  def markdown(listing: Listing): Markdown =
    val page = Page(offset = listing.offset, shown = Count.of(listing.articles), total = listing.total)
    if listing.articles.isEmpty then Markdown.lines(Vector(s"_No matching articles._${Count.past(page)}"))
    else
      Markdown.lines(
        Vector(Count.header(page) + "\n\n" + listing.articles.map(line).mkString("\n") + Count.footer(page))
      )

  private def line(row: Row): String =
    val meta = Vector(row.kind.shown, Year.span(start = row.periodStart, end = row.periodEnd), tags(row))
      .map(_.trim)
      .filter(_.nonEmpty)
      .mkString(" · ")
    val summary = row.summary.fold("")(found => s"\n  ${found.shown.trim}")
    s"- **${row.slug.shown}** — ${row.title.shown}\n  _${meta}_$summary"

  private def tags(row: Row): String = row.tags.map(_.shown).mkString(", ")
