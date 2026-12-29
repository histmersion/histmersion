package com.histmersion
package web.library

import api.library.Citekey
import api.research.articles.Slug
import web.explore.Filter
import web.windows.WindowKey

import munit.FunSuite

final class PageWindowLawSuite extends FunSuite:
  test("a source window reads the server's page fragment"):
    assertEquals(
      PageWindow.call(WindowKey.Source(Citekey("page2021_prisma")), Vector.empty).map(_.path),
      Some("/source/page2021_prisma?fragment=true")
    )

  test("a link's own query is kept and its fragment flag is the window's"):
    assertEquals(
      PageWindow.call(WindowKey.Article(Slug("roman-roads")), Vector("full" -> "true", "fragment" -> "no")).map(_.path),
      Some("/article/roman-roads?full=true&fragment=true")
    )

  test("only sources and articles have a page window"):
    assertEquals(PageWindow.call(WindowKey.Graph(Citekey("page2021_prisma")), Vector.empty), None)

  test("an in-page anchor scrolls"):
    assertEquals(PageWindow.followed("#finding-3"), Some(PageWindow.Link.Anchor("finding-3")))

  test("a chip link refines the shared filter"):
    assertEquals(
      PageWindow.followed("/#author=Matthew%20James%20Page"),
      Filter.Chip.Field.Authors.chip("Matthew James Page").map(PageWindow.Link.Refine(_))
    )
    assertEquals(
      PageWindow.followed("/#topic=methodology"),
      Filter.Chip.Field.Topics.chip("methodology").map(PageWindow.Link.Refine(_))
    )

  test("an unknown filter key is no chip"):
    assertEquals(PageWindow.refined("/#colour=red"), None)

  test("source and article links open their windows with their query"):
    assertEquals(
      PageWindow.followed("/source/page2021_prisma?full=true"),
      Some(PageWindow.Link.Open(WindowKey.Source(Citekey("page2021_prisma")), Vector("full" -> "true")))
    )
    assertEquals(
      PageWindow.followed("/article/peer-review-and-theory-status"),
      Some(PageWindow.Link.Open(WindowKey.Article(Slug("peer-review-and-theory-status")), Vector.empty))
    )

  test("links elsewhere are left to the browser"):
    assertEquals(PageWindow.followed("https://doi.org/10.1136/bmj.n71"), None)
    assertEquals(PageWindow.followed("#"), None)
