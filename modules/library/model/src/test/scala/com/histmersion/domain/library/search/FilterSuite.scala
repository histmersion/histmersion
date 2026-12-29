package com.histmersion
package domain.library.search

import domain.kernel.time.Year
import domain.library.sources.Source

import munit.FunSuite

final class FilterSuite extends FunSuite:
  private def asked: Filter = Filter(
    words = None,
    title = None,
    tags = Vector(Filter.Tag("zq-trade"), Filter.Tag("ZQ-Oracle"), Filter.Tag("Zq-Trade")),
    authors = Vector(Filter.AuthorPart("Bo"), Filter.AuthorPart("ann"), Filter.AuthorPart("BO")),
    places = Vector(Filter.PlaceWord("zq_tell"), Filter.PlaceWord("Zq_tell"), Filter.PlaceWord("zq_tell")),
    topics = Vector(Filter.Topic("trade")),
    statuses = Vector(Source.Status.Superseded, Source.Status.Contested, Source.Status.Superseded),
    years = Filter.Bounds(lower = Some(Year(2005L)), upper = Some(Year(1980L))),
    span = Filter.Bounds(lower = None, upper = Some(Year(-1200L))),
    box = None,
    goal = None,
    sort = Filter.Sort.Relevance
  )

  test("normalised: each list once per value, ignoring case where the search does, in the proof's order"):
    val normal = Filter.normalised(asked)
    assertEquals(normal.tags, Vector(Filter.Tag("ZQ-Oracle"), Filter.Tag("zq-trade")))
    assertEquals(normal.authors, Vector(Filter.AuthorPart("ann"), Filter.AuthorPart("Bo")))
    assertEquals(normal.places, Vector(Filter.PlaceWord("Zq_tell"), Filter.PlaceWord("zq_tell")))
    assertEquals(normal.statuses, Vector(Source.Status.Contested, Source.Status.Superseded))
    assertEquals(normal.topics, Vector(Filter.Topic("trade")))

  test("normalised: inverted bounds are swapped, an open side stays open"):
    val normal = Filter.normalised(asked)
    assertEquals(normal.years, Filter.Bounds(lower = Some(Year(1980L)), upper = Some(Year(2005L))))
    assertEquals(normal.span, Filter.Bounds(lower = None, upper = Some(Year(-1200L))))

  test("normalised: relevance without words is the citation order; with words it stays relevance"):
    assertEquals(Filter.normalised(asked).sort, Filter.Sort.Cited)
    val worded = Filter.normalised(
      Filter(
        words = Some(Filter.Words("walls")),
        title = None,
        tags = Vector.empty,
        authors = Vector.empty,
        places = Vector.empty,
        topics = Vector.empty,
        statuses = Vector.empty,
        years = Filter.Bounds.open,
        span = Filter.Bounds.open,
        box = None,
        goal = None,
        sort = Filter.Sort.Relevance
      )
    )
    assertEquals(worded.sort, Filter.Sort.Relevance)

  test("normalised is idempotent"):
    assertEquals(Filter.normalised(Filter.normalised(asked)), Filter.normalised(asked))
    assertEquals(Filter.normalised(Filter.everything), Filter.normalised(Filter.normalised(Filter.everything)))

  test("a filter narrows when any criterion is set; the sort alone is no criterion"):
    assertEquals(Filter.everything.narrowing, None)
    assertEquals(asked.narrowing, Some(asked))
    val titled = Filter(
      words = None,
      title = Some(Filter.TitlePart("walls")),
      tags = Vector.empty,
      authors = Vector.empty,
      places = Vector.empty,
      topics = Vector.empty,
      statuses = Vector.empty,
      years = Filter.Bounds.open,
      span = Filter.Bounds.open,
      box = None,
      goal = None,
      sort = Filter.Sort.Title
    )
    assertEquals(titled.narrowing, Some(titled))
    assertEquals(titled.untitled.narrowing, None)
    assertEquals(titled.untitled.sort, Filter.Sort.Title)
    assertEquals(asked.untitled, asked)
