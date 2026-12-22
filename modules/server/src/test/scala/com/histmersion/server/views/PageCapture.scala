package com.histmersion
package server.views

import api.kernel.SessionToken
import api.kernel.Html.html
import domain.library.page.SourcePage
import server.{ServerPages, TestComposition}

final case class PageCapture(master: String):
  def adapted: String =
    val styled = master
      .replaceAll("""class="chip chip-[a-z]+"""", "class=\"chip\"")
      .replace("class=\"reading article-body\"", "class=\"reading\"")
      .replace("class=\"toggle match-nav\"", "class=\"toggle\"")
      .replace(" class=\"next-match\"", "")
    if !styled.contains("<!doctype html>") then styled
    else
      val title = styled.substring(styled.indexOf("<title>") + 7, styled.indexOf(" · Histmersion</title>"))
      val inner = styled.substring(styled.indexOf("<main id=\"page-content\">") + 24, styled.indexOf("</main>"))
      val framed = ServerPages
        .framed(
          "TITLE",
          html"BODY",
          SourcePage.Shell.Page,
          ServerPages.Frame(TestComposition.build, None),
          ServerPages.Kind.Article
        )
        .markup
        .replace("TITLE", title)
        .replace("BODY", inner)
      styled.take(styled.indexOf("<!doctype html>")) + framed

object PageCapture:
  def served(page: String): String = page.replaceAll(s"""<meta name="${SessionToken.meta}" content="[^"]*">""", "")
