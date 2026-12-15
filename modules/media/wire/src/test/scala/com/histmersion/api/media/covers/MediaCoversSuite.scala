package com.histmersion
package api.media.covers

import api.media.assets.Asset
import api.media.pictures.Picture
import kernel.boundary.text.Show.shown

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import munit.FunSuite

final class MediaCoversSuite extends FunSuite:
  test("covers requests retain omitted defaults and reject unknown fields"):
    val empty = readFromString[MediaCovers.Request]("{}")
    assertEquals(empty.limit, None)
    assertEquals(empty.citekey, None)
    assertEquals(empty.covers, None)
    val _ = intercept[Exception](readFromString[MediaCovers.Request]("""{"unknown":true}"""))
    val full = readFromString[MediaCovers.Request](
      """{"dryRun":false,"covers":true,"illustrations":false,"limit":3,"citekey":"book","refresh":true,"isbn":"9781234567890"}"""
    )
    assertEquals(readFromString[MediaCovers.Request](writeToString(full)), full)

  test("unbounded and invalid limits retain master's covers default"):
    assertEquals(MediaCovers.Limit.bounded(None), MediaCovers.Limit(Int.MaxValue))
    assertEquals(MediaCovers.Limit.bounded(Some(MediaCovers.Limit(0))), MediaCovers.Limit(Int.MaxValue))
    assertEquals(MediaCovers.Limit.bounded(Some(MediaCovers.Limit(3))), MediaCovers.Limit(3))

  test("skipped tallies sort by descending count and binary Unicode key ties"):
    val keys = Vector(
      MediaCovers.Text("𐎀"),
      MediaCovers.Text("á"),
      MediaCovers.Text("a"),
      MediaCovers.Text("\uE000"),
      MediaCovers.Text("A")
    )
    val ordered = MediaCovers.Text.ordered(keys)
    assertEquals(ordered.map(_.shown), Vector("A", "a", "á", "\uE000", "𐎀"))
    val tallies = ordered.map(key =>
      MediaCovers.Tally(
        key,
        if key == MediaCovers.Text("á") then MediaCovers.Count(2) else MediaCovers.Count(1),
        MediaCovers.Flag(literal = true)
      )
    )
    assertEquals(MediaCovers.Count.ranked(tallies).map(_.key.shown), Vector("á", "A", "a", "\uE000", "𐎀"))
    assertEquals(
      MediaCovers.Text
        .ordered(
          Vector(
            MediaCovers.Text("A𐎀A"),
            MediaCovers.Text("A𐎀"),
            MediaCovers.Text("A"),
            MediaCovers.Text("AA"),
            MediaCovers.Text("A\uE000"),
            MediaCovers.Text("")
          )
        )
        .map(_.shown),
      Vector("", "A", "AA", "A\uE000", "A𐎀", "A𐎀A")
    )

  test("the shared report renders its preview, selection, skipped totals and failures"):
    val report = MediaCovers.Report(
      MediaCovers.Flag(literal = true),
      sources = MediaCovers.Count(2),
      covers = MediaCovers.Count(1),
      illustrations = MediaCovers.Count(0),
      Vector(
        MediaCovers.Line(
          Asset.Source("book"),
          role = MediaCovers.Text("cover"),
          Picture.Provider("open-library"),
          detail = MediaCovers.Text("isbn:9781234567890")
        )
      ),
      Vector(
        MediaCovers.Tally(
          MediaCovers.Text("cover: Open Library has no cover"),
          MediaCovers.Count(1),
          MediaCovers.Flag(literal = true)
        )
      ),
      Vector(MediaCovers.Text("other: unavailable"))
    )
    assertEquals(readFromString[MediaCovers.Report](writeToString(report)), report)
    val text = MediaCovers.markdown(report).shown
    assert(text.contains("dry run — nothing stored"))
    assert(text.contains("2 sources looked at · would link 1 cover and 0 illustrations"))
    assert(text.contains("isbn:9781234567890"))
    assert(text.contains("Open Library has no cover: 1"))
    assert(text.contains("other: unavailable"))
