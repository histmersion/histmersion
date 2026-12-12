package com.histmersion
package api.research.articles

import api.kernel.creator.Creation
import api.kernel.time.Year
import api.library.Citekey
import api.library.sources.Source
import kernel.Newtype
import kernel.boundary.text.Show.shown

import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.time.Instant
import java.util.UUID

final class ListingMarkdownSuite extends FunSuite:
  private object Moment extends Newtype[Instant, Pure]:
    def at(text: String): T = carry(Instant.parse(text))

  private object Ident extends Newtype[UUID, Pure]:
    def of(text: String): T = carry(UUID.fromString(text))

  private def unreviewed: Review.Badge = Review.Badge(
    state = Review.State.Unreviewed,
    label = Review.Label("not reviewed"),
    detail = Review.Detail("Not reviewed yet."),
    openMajors = Review.Count(0),
    openMinors = Review.Count(0),
    findings = Review.Count(0),
    runs = Review.Count(0),
    round = None
  )

  private def row(
      slug: Slug,
      title: Article.Title,
      kind: Article.Kind,
      summary: Option[Article.Summary],
      start: Option[Year]
  ): Listing.Row =
    Listing.Row(
      slug = slug,
      title = title,
      kind = kind,
      summary = summary,
      tags = Vector(Article.Tag("zr-art"), Article.Tag("walls")),
      regions = Vector.empty,
      periodStart = start,
      periodEnd = start.map(_ => Year(-1400)),
      updatedAt = Article.At.lift.carried(Moment.at("2026-12-12T10:00:00Z")),
      review = unreviewed
    )

  private def walls: Listing.Row =
    row(
      Slug("zr_walls"),
      Article.Title("The walls of Zrtown"),
      Article.Kind("concept"),
      Some(Article.Summary("When the walls rose.")),
      Some(Year(-1600))
    )
  private def culture: Listing.Row =
    row(Slug("zr_culture"), Article.Title("The Zr culture"), Article.Kind("culture"), None, None)

  private def listed(rows: Vector[Listing.Row], offset: Listing.Count, total: Listing.Count): Listing =
    val page = Listing.Page(offset = offset, shown = Listing.Count.of(rows), total = total)
    Listing(
      articles = rows,
      kinds = Vector.empty,
      next = Listing.Count.next(page),
      offset = page.offset,
      total = page.total
    )

  test("a whole list is counted in its heading, each article with its meta line and summary"):
    assertNoDiff(
      Listing.markdown(listed(Vector(walls, culture), offset = Listing.Count(0), total = Listing.Count(2))).shown,
      """### 2 article(s)
        |
        |- **zr_walls** — The walls of Zrtown
        |  _concept · 1600 BCE–1400 BCE · zr-art, walls_
        |  When the walls rose.
        |- **zr_culture** — The Zr culture
        |  _culture · zr-art, walls_""".stripMargin
    )

  test("a page names the rows shown, the next offset and the limit that lists the whole set"):
    val page = listed(Vector(culture, walls), offset = Listing.Count(1), total = Listing.Count(6))
    assertEquals(page.next, Some(Listing.Count(3)))
    assert(Listing.markdown(page).shown.startsWith("### 2 of 6 article(s)\n\n"))
    assert(
      Listing.markdown(page).shown.endsWith("\n\n_showing 2–3 of 6 — next: offset=3 — full set: limit=6_"),
      Listing.markdown(page).shown
    )
    assertEquals(listed(Vector(walls), offset = Listing.Count(5), total = Listing.Count(6)).next, None)

  test("an empty list says so, and an offset past the end says how many there are"):
    assertNoDiff(
      Listing.markdown(listed(Vector.empty, offset = Listing.Count(0), total = Listing.Count(0))).shown,
      "_No matching articles._"
    )
    assertNoDiff(
      Listing.markdown(listed(Vector.empty, offset = Listing.Count(7), total = Listing.Count(6))).shown,
      "_No matching articles._\n\n_offset=7 is past the end: there are 6_"
    )

  private def shown: Article.Shown = Article.Shown(
    article = Article.Row(
      slug = Slug("zr_walls"),
      title = Article.Title("The walls of Zrtown"),
      kind = Article.Kind("concept"),
      body = Article.Body("## The question\n\nWhen were the walls raised [[zralpha1990_walls]]?\n"),
      summary = Some(Article.Summary("When the walls of Zrtown rose [[zralpha1990_walls]].")),
      tags = Vector.empty,
      regions = Vector.empty,
      periodStart = None,
      periodEnd = None,
      updatedAt = Article.At.lift.carried(Moment.at("2026-12-12T10:00:00Z")),
      uid = Article.Uid.lift.carried(Ident.of("00000000-0000-7000-8000-000000000001")),
      creator = Creation(Creation.Kind.Manual, None, None, None, None, None),
      createdAt = None
    ),
    backlinks = Vector(Backlink(Backlink.Id("zr_index"), Backlink.Referrer.Article, Article.Title("Zr *index*"))),
    sourcesCited = Vector(
      Article.Cited(
        citekey = Citekey("zralpha1990_walls"),
        title = Some(Source.Title("The Walls of Zrtown")),
        year = Some(Year(1990)),
        status = None,
        authors = Vector(Source.Author("Zrauthor, Ann")),
        doi = None
      )
    ),
    formatting = Vector.empty,
    coverage = None
  )

  private def parts(asked: Article.Parts): String = Article.Shown.markdown(shown, Some(asked)).shown

  test("the summary part is the lede without its Markdown, in italics"):
    assertNoDiff(parts(Article.Parts("summary")), "_When the walls of Zrtown rose zralpha1990walls._")

  test("the cited and backlinks parts open with their section, teasers stripped of Markdown"):
    assertEquals(
      parts(Article.Parts("cited")),
      "\n\n## Sources cited (1)\n\n- [[zralpha1990_walls]] — Zrauthor 1990 · _The Walls of Zrtown_"
    )
    assertEquals(parts(Article.Parts(" Backlinks ")), "\n\n## Backlinks (1)\n\n- [[zr_index]] — Zr index")

  test("several parts come in the article's order, whatever order they are asked in"):
    assertEquals(
      parts(Article.Parts("cited,body")),
      "# The walls of Zrtown\n\n_concept_\n\n## The question\n\nWhen were the walls raised [[zralpha1990_walls]]?" +
        "\n\n\n\n## Sources cited (1)\n\n- [[zralpha1990_walls]] — Zrauthor 1990 · _The Walls of Zrtown_"
    )

  test("a part it does not know is left out; with none left, it says no part was selected"):
    assertNoDiff(parts(Article.Parts("all")), "# The walls of Zrtown\n\n_(no parts selected)_")
    assertNoDiff(parts(Article.Parts("summary,nonsense")), "_When the walls of Zrtown rose zralpha1990walls._")

  test("no parts asked is the whole article"):
    assertEquals(Article.Shown.markdown(shown, None), Article.Shown.markdown(shown))
