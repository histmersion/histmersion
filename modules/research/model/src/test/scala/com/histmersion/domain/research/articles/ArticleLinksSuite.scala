package com.histmersion
package domain.research.articles

import domain.library.Citekey

import munit.FunSuite

final class ArticleLinksSuite extends FunSuite:
  private def page: Slug = Slug("zr_page")

  private def linked(body: Article.Body, canonical: Map[Citekey, Citekey]): Set[Article.Link] =
    Article.Link.of(page, body, canonical)

  private def source(target: Article.Target): Article.Link = Article.Link(page, Article.Link.Kind.Source, target)

  private def article(target: Article.Target): Article.Link = Article.Link(page, Article.Link.Kind.Article, target)

  test("plain, labelled and anchored links all yield the bare target, once each"):
    assertEquals(
      Article.Body("see [[sea_peoples]], [[cline2014_year|Cline]] and [[sea_peoples#The textual record]]").targets,
      Vector(Article.Target("sea_peoples"), Article.Target("cline2014_year"))
    )

  test("backslash-escaped links, as a timeline page writes them, are links"):
    assertEquals(
      Article.Body("""a \[\[haak2015_massive\]\] b \[\[europe\]\]""").targets,
      Vector(Article.Target("haak2015_massive"), Article.Target("europe"))
    )

  test("image embeds and anchor-only links are no links"):
    assertEquals(Article.Body("![[migrations_timeline.png]] and [[#Source catalog|the catalog]]").targets, Vector.empty)

  test("a bracketed phrase that is not slug-shaped is left alone"):
    assertEquals(Article.Body("[[Not A Key]] [[wiki/sources/]]").targets, Vector.empty)

  test("two links on one line stay two links"):
    assertEquals(
      Article.Body("[[a_one]] and [[b_two]]").targets,
      Vector(Article.Target("a_one"), Article.Target("b_two"))
    )

  test("a link is a source when the library knows the name, else an article, dangling or not"):
    assertEquals(
      linked(
        Article.Body("[[cline2014_year]] [[sea_peoples]] [[nobody2019_ghost]]"),
        Map(Citekey("cline2014_year") -> Citekey("cline2014_year"))
      ),
      Set(
        source(Article.Target("cline2014_year")),
        article(Article.Target("sea_peoples")),
        article(Article.Target("nobody2019_ghost"))
      )
    )

  test("a former citekey and a unique short form cite the source under its current citekey"):
    assertEquals(
      linked(
        Article.Body("[[allentoft2015]] and [[knapp2016_old]]"),
        Map(
          Citekey("allentoft2015") -> Citekey("allentoft2015_population"),
          Citekey("knapp2016_old") -> Citekey("knapp2016_seven")
        )
      ),
      Set(source(Article.Target("allentoft2015_population")), source(Article.Target("knapp2016_seven")))
    )

  test("a source wins over an article of the same name: a citekey is a citation"):
    assertEquals(
      linked(Article.Body("[[x_paper]]"), Map(Citekey("x_paper") -> Citekey("x_paper"))),
      Set(source(Article.Target("x_paper")))
    )

  test("an escaped link to a source cites it, and a page never links to itself"):
    assertEquals(
      linked(
        Article.Body("""\[\[cline2014_year\]\] and [[zr_page]]"""),
        Map(Citekey("cline2014_year") -> Citekey("cline2014_year"))
      ),
      Set(source(Article.Target("cline2014_year")))
    )
