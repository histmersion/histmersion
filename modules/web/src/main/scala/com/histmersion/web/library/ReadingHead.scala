package com.histmersion
package web.library

import api.kernel.creator.Creation.line
import api.kernel.time.Year
import api.library.search.Spot
import api.library.sources.Source
import api.research.articles.{Article, Listing}
import web.time.DateText.given

final case class ReadingHead(
    what: String,
    title: String,
    authors: String,
    status: Option[Source.Status],
    period: String,
    regions: String,
    summary: Option[String],
    created: Option[String]
)

object ReadingHead:
  private def joined(parts: Vector[String]): String = parts.map(_.trim).filter(_.nonEmpty).mkString(" · ")
  private def present(text: Option[String]): Option[String] = text.map(_.trim).filter(_.nonEmpty)

  def kindWord(kind: Spot.Kind): String = kind match
    case Spot.Kind.Unknown => ""
    case Spot.Kind.Book    => "Book"
    case Spot.Kind.Chapter => "Chapter"
    case Spot.Kind.Paper   => "Paper"
    case Spot.Kind.Thesis  => "Thesis"
    case Spot.Kind.Dataset => "Dataset"

  def of(row: TableRow): ReadingHead =
    ReadingHead(
      what = joined(Vector(if row.status.isEmpty then "Article" else "", row.kind, row.year)),
      title = row.title,
      authors = if row.status.isDefined then row.byline else "",
      status = row.status,
      period = row.period,
      regions = if row.status.isEmpty then row.byline else "",
      summary = None,
      created = None
    )

  def of(source: Source.Detail): ReadingHead =
    val kind = Spot.kindOf(source.doi, source.venue, source.provenance, source.tags, source.topics)
    ReadingHead(
      what = joined(
        Vector(
          kindWord(kind),
          source.venue.fold("")(LibraryPage.written(_)),
          source.year.fold("")(LibraryPage.written(_))
        )
      ),
      title = LibraryPage.written(source.title),
      authors = source.authors.map(LibraryPage.written(_)).mkString(", "),
      status = Some(source.status),
      period = Year.span(start = source.periodStart, end = source.periodEnd),
      regions = source.regions.map(region => TableRow.labelled(LibraryPage.written(region))).mkString(" · "),
      summary = present(source.summary.map(LibraryPage.written(_))),
      created = Some(source.creator.line(Some(LibraryPage.written(source.createdAt))))
    )

  def of(row: Listing.Row): ReadingHead =
    ReadingHead(
      what = joined(Vector("Article", TableRow.labelled(LibraryPage.written(row.kind)))),
      title = LibraryPage.written(row.title),
      authors = "",
      status = None,
      period = Year.span(start = row.periodStart, end = row.periodEnd),
      regions = row.regions.map(region => TableRow.labelled(LibraryPage.written(region))).mkString(" · "),
      summary = present(row.summary.map(LibraryPage.written(_))),
      created = None
    )

  def of(article: Article.Row): ReadingHead =
    ReadingHead(
      what = joined(Vector("Article", TableRow.labelled(LibraryPage.written(article.kind)))),
      title = LibraryPage.written(article.title),
      authors = "",
      status = None,
      period = Year.span(start = article.periodStart, end = article.periodEnd),
      regions = article.regions.map(region => TableRow.labelled(LibraryPage.written(region))).mkString(" · "),
      summary = present(article.summary.map(LibraryPage.written(_))),
      created = Some(article.creator.line(article.createdAt.map(LibraryPage.written(_))))
    )
