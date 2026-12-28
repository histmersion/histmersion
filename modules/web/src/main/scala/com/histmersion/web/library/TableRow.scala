package com.histmersion
package web.library

import api.kernel.time.Year
import api.library.search.Search
import api.library.sources.Source
import api.personal.Target
import api.research.articles.Listing
import web.windows.WindowKey

final case class TableRow(
    key: WindowKey,
    target: Target,
    title: String,
    byline: String,
    year: String,
    status: Option[Source.Status],
    kind: String,
    period: String,
    page: String
)

object TableRow:
  val shownAuthors: Int = 3

  def authors(names: Vector[String]): String =
    val named = names.map(_.trim).filter(_.nonEmpty)
    if named.size <= shownAuthors then named.mkString(", ")
    else named.take(shownAuthors).mkString(", ") + " et al."

  def labelled(word: String): String =
    val spaced = word.trim.replace('_', ' ').replace('-', ' ')
    if spaced.isEmpty then spaced else s"${spaced.head.toUpper}${spaced.tail}"

  def of(hit: Search.Hit): TableRow =
    val source = hit.source
    TableRow(
      key = WindowKey.Source(source.citekey),
      target = MyLibrary.source(source.citekey),
      title = LibraryPage.written(source.title),
      byline = authors(source.authors.map(LibraryPage.written(_))),
      year = source.year.fold("")(LibraryPage.written(_)),
      status = Some(source.status),
      kind = "",
      period = Year.span(start = source.periodStart, end = source.periodEnd),
      page = ReadingPane.path(source.citekey)
    )

  def of(row: Listing.Row): TableRow =
    TableRow(
      key = WindowKey.Article(row.slug),
      target = MyLibrary.article(row.slug),
      title = LibraryPage.written(row.title),
      byline = row.regions.map(region => labelled(LibraryPage.written(region))).mkString(" · "),
      year = "",
      status = None,
      kind = labelled(LibraryPage.written(row.kind)),
      period = Year.span(start = row.periodStart, end = row.periodEnd),
      page = ReadingPane.articlePath(row.slug)
    )
