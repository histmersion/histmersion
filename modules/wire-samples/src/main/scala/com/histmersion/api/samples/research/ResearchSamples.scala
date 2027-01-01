package com.histmersion
package api.samples.research

import api.kernel.time.Year
import api.research.articles.{Article, Listing, Review, Slug}
import api.samples.WireSample
import kernel.boundary.json.NewtypeJson.given

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString

object ResearchSamples:
  def badge: Review.Badge =
    Review.Badge(
      state = Review.State.Passed,
      label = Review.Label("passed"),
      detail = Review.Detail("no open findings"),
      openMajors = Review.Count(0),
      openMinors = Review.Count(0),
      findings = Review.Count(2),
      runs = Review.Count(1),
      round = Some(Review.Number(1))
    )

  def row: Listing.Row =
    Listing.Row(
      slug = Slug("late-bronze-age-collapse"),
      title = Article.Title("The Late Bronze Age collapse"),
      kind = Article.Kind("topic"),
      summary = Some(
        Article.Summary(
          "How the **palace economies** of the eastern Mediterranean ended, from [[ugarit|Ugarit]] to Pylos, " +
            "and what the destruction layers, the Sea Peoples' inscriptions and the drought proxies each say about it."
        )
      ),
      tags = Vector(Article.Tag("collapse"), Article.Tag("bronze-age")),
      regions = Vector(Article.Region("Aegean")),
      periodStart = Some(Year(-30L)),
      periodEnd = Some(Year(30L)),
      updatedAt = readFromString[Article.At]("\"2026-12-01T00:00:00Z\""),
      review = badge
    )

  def listing: Listing =
    Listing(
      articles = Vector(row),
      kinds = Vector(Listing.Tally(kind = Article.Kind("topic"), count = Listing.Count(21))),
      next = Some(Listing.Count(1)),
      offset = Listing.Count(0),
      total = Listing.Count(21)
    )

  def exported: Vector[WireSample] = Vector(
    WireSample.of(WireSample.File("research/articles"), listing)
  )
