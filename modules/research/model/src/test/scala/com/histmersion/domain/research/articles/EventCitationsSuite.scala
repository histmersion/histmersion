package com.histmersion
package domain.research.articles

import domain.catalogue.events.Event

import munit.FunSuite

final class EventCitationsSuite extends FunSuite:
  private def ref(slug: Event.ArticleRef.Slug, citekey: Event.Citekey): Event.ArticleRef =
    Event.ArticleRef(slug = slug, title = Event.ArticleRef.Title("a title"), citekey = citekey)

  private val (walls, index, bronze) =
    (Event.ArticleRef.Slug("walls"), Event.ArticleRef.Slug("index"), Event.ArticleRef.Slug("bronze"))

  private val (early, late) = (Event.Citekey("zq1990_a"), Event.Citekey("zq2001_b"))

  test("an article citing several of an event's sources is named once, with its first source, in slug order"):
    assertEquals(
      EventCitations.firstPerArticle(Vector(ref(walls, late), ref(index, late), ref(walls, early), ref(bronze, early))),
      Vector(ref(bronze, early), ref(index, late), ref(walls, early))
    )

  test("no citing article gives none"):
    assertEquals(EventCitations.firstPerArticle(Vector.empty), Vector.empty)
