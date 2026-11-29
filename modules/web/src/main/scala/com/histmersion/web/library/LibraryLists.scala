package com.histmersion
package web.library
import com.histmersion.util.problem.{Legacy, Problem}

import hearth.kindlings.optics.syntax.*

import com.histmersion.api.Api
import com.histmersion.api.library.{Filter, Hit}
import com.histmersion.web.{ApiClient, Latest, LibrarySection, UiState}
import com.histmersion.web.ui.Layout
import com.raquo.laminar.api.L.*
import org.scalajs.dom

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import com.histmersion.api.research.Article
import com.histmersion.api.Offset
import com.histmersion.web.ErrorLine
import com.histmersion.api.RowCount
import com.histmersion.lint.{tolerated, LintRule}

object LibraryLists:
  val sources: Var[ListPage[Hit]] = Var(ListPage())
  val articles: Var[ListPage[Article.Summary]] = Var(ListPage())

  private val latestSources = Latest()
  private val latestArticles = Latest()
  private var readFor: Option[String] = None
  private var timer: Int = 0

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def sort: LibrarySort = LibrarySort.of(UiState.librarySort.now().map(LibrarySort.Wire(_)))

  def filter(): Filter = UiState.toFilter(except = Set(UiState.ToFilterExcept("bbox")))

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def key(f: Filter): String = s"$f|${sort.wire.value}"

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def keys(section: LibrarySection): List[TableRow.Key] =
    if section == LibrarySection.Articles then articles.now().rows.map(a => TableRow.Key(a.slug.value))
    else sources.now().rows.map(h => TableRow.Key(h.source.citekey.value))

  def refresh(): Unit =
    val f = filter()
    if !readFor.contains(key(f)) then
      readFor = Some(key(f))
      readSources(f, Offset(0))
      readArticles(f, Offset(0))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def refreshSoon(): Unit =
    dom.window.clearTimeout(timer)
    timer = dom.window.setTimeout(
      () => refresh(),
      UiState.reloadDelay(UiState.ReloadDelayNormalMs(Layout.tabReloadMs.value)).value
    )

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def turnTo(section: LibrarySection, offset: Offset): Unit =
    if section == LibrarySection.Articles then readArticles(filter(), offset) else readSources(filter(), offset)

  @tolerated(LintRule.Copy, "pending G19 (lenses instead of .copy)")
  @tolerated(LintRule.RawRequest, "pending G107 (requests through the one Request type)")
  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(LintRule.G60FromString, "pending G60 (problems built from cases, not text)")
  private def readSources(f: Filter, offset: Offset): Unit =
    sources.update(_.copy(loading = true, error = None))
    val page = f
      .modify(_.sort)
      .setTo(sort.sort)
      .modify(_.limit)
      .setTo(Filter.Limit(Layout.libraryPage.value))
      .modify(_.offset)
      .setTo(Filter.Offset(offset.value))
    latestSources(ApiClient.sources(page))(
      r => sources.set(ListPage(r.hits, r.offset, r.total, loaded = true)),
      m => sources.update(_.copy(loading = false, loaded = true, error = Some(Problem.Unclassified(Legacy.Text(m)))))
    )

  @tolerated(LintRule.Copy, "pending G19 (lenses instead of .copy)")
  @tolerated(LintRule.RawRequest, "pending G107 (requests through the one Request type)")
  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(LintRule.G60FromString, "pending G60 (problems built from cases, not text)")
  private def readArticles(f: Filter, offset: Offset): Unit =
    articles.update(_.copy(loading = true, error = None))
    val page = f
      .modify(_.limit)
      .setTo(Filter.Limit(Layout.libraryPage.value))
      .modify(_.offset)
      .setTo(Filter.Offset(offset.value))
    latestArticles(ApiClient.articles(Api.ArticleQuery(page)))(
      r => articles.set(ListPage(r.articles, r.offset, r.total, loaded = true)),
      m => articles.update(_.copy(loading = false, loaded = true, error = Some(Problem.Unclassified(Legacy.Text(m)))))
    )

  @tolerated(LintRule.RawRequest, "pending G107 (requests through the one Request type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def everything(): Future[RowCount] =
    ApiClient
      .sources(Filter(limit = Filter.Limit(1)))
      .zip(ApiClient.articles(Api.ArticleQuery(Filter(limit = Filter.Limit(1)))))
      .map((s, a) => RowCount(s.total.value + a.total.value))
