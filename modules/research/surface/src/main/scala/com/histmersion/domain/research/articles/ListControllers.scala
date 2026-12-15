package com.histmersion
package domain.research.articles

import api.kernel.time.Year as WireYear
import api.library.search.Search as WireSearch
import api.research.articles.{Article as WireArticle, Listing as Wire, Slug as WireSlug}
import domain.automation.subjects.Goal
import domain.kernel.paging.Paging
import domain.kernel.problem.Problems
import domain.library.search.{Filter, Search}
import domain.research.articles.review.{Review, ReviewService}

final class ListControllers(
    listings: ListingService,
    reviews: ReviewService,
    filtering: ListControllers.Filtering,
    limits: Search.Limits
):
  def list(asked: Wire.Asked): Either[Problems, Wire] =
    val page = limits.paging(
      limit = asked.sources.limit.map(Paging.Asked.lift.carried(_)),
      from = asked.sources.offset.map(Paging.Asked.lift.carried(_))
    )
    for
      filter <- filtering.parsed(asked.sources)
      found <- listings.listed(
        Listing.Asked(
          kind = asked.kind.map(Article.Kind.Word.lift.carried(_)).flatMap(Listing.kind),
          text = asked.text.map(Listing.Text.lift.carried(_)).flatMap(Listing.Text.stated),
          title = filter.title.map(Listing.TitlePart.lift.carried(_)).flatMap(Listing.TitlePart.stated),
          sources = filter.untitled,
          goal = asked.goal.map(Goal.Slug.lift.carried(_)),
          page = page
        )
      )
      badges <- reviews.badges(found.rows.map(_.slug).toSet)
    yield ListControllers.wire(found, page, badges)

object ListControllers:
  trait Filtering:
    def parsed(asked: WireSearch.Asked): Either[Problems, Filter]

  private def unreviewed: Review.Badge = Review.Badge.of(Review.Facts(None, None, None, Vector.empty))

  def wire(found: Listing, page: Paging, badges: Map[Slug, Review.Badge]): Wire =
    val rows = found.rows.map(row => wire(row, badges.getOrElse(row.slug, unreviewed)))
    val offset = Wire.Count.lift.carried(page.from)
    val total = Wire.Count.lift.carried(found.total)
    Wire(
      articles = rows,
      kinds = found.kinds.map(tally =>
        Wire.Tally(
          kind = WireArticle.Kind.lift.carried(Article.Kind.word(tally.kind)),
          count = Wire.Count.lift.carried(tally.count)
        )
      ),
      next = Wire.Count.next(Wire.Page(offset = offset, shown = Wire.Count.of(rows), total = total)),
      offset = offset,
      total = total
    )

  private def wire(row: Listing.Row, badge: Review.Badge): Wire.Row =
    Wire.Row(
      slug = WireSlug.lift.carried(row.slug),
      title = WireArticle.Title.lift.carried(row.title),
      kind = WireArticle.Kind.lift.carried(Article.Kind.word(row.kind)),
      summary = row.summary.map(WireArticle.Summary.lift.carried(_)),
      tags = row.tags.map(WireArticle.Tag.lift.carried(_)),
      regions = row.regions.map(WireArticle.Region.lift.carried(_)),
      periodStart = row.period.map(period => WireYear.lift.carried(period.start)),
      periodEnd = row.period.map(period => WireYear.lift.carried(period.end)),
      updatedAt = WireArticle.At.lift.carried(row.updated),
      review = ReviewControllers.badge(badge)
    )
