package com.histmersion
package web.explore

import api.kernel.time.Year
import api.library.findings.Finding
import api.library.search.Search
import web.kernel.route.Hashed

import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

final class FilterLawSuite extends FunSuite:
  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(300), property)
    assert(result.passed, result.status.toString)

  private val hashed = summon[Hashed[Filter]]

  private def travelled(filter: Filter): Filter =
    hashed.state(Hashed.entries(Hashed.fragment(hashed.entries(filter))))

  private val text: Gen[String] = Gen.oneOf(
    Gen.alphaNumStr,
    Gen.oneOf("a&b=c", "50% + more", "#hash?", "Ægæan · Κνωσός", "𐎀 ugarit", "  spaced  ", "", "comma, list")
  )

  private val year: Gen[Year] =
    Gen.choose(-12000L, 2026L).map(number => Filter.present[Year](number.toString).getOrElse(Year(1L)))

  private val degrees: Gen[Finding.Degrees] =
    Gen
      .choose(-180.0, 180.0)
      .map(number => Filter.present[Finding.Degrees](number.toString).getOrElse(Finding.Degrees(0.0)))

  private val chip: Gen[Filter.Chip] =
    for
      field <- Gen.oneOf(Filter.Chip.Field.values.toVector)
      written <- text
    yield field.chip(written).getOrElse(Filter.Chip.Tag(Search.Tag("bronze")))

  private val box: Gen[Filter.Box] =
    for
      west <- degrees
      south <- degrees
      east <- degrees
      north <- degrees
    yield Filter.Box(west = west, south = south, east = east, north = north)

  private val filter: Gen[Filter] =
    for
      words <- text.map(Filter.words)
      title <- text.map(written => Filter.present[Search.TitlePart](written))
      chips <- Gen.listOf(chip).map(_.toVector)
      yearFrom <- Gen.option(year)
      yearTo <- Gen.option(year)
      from <- Gen.option(year)
      to <- Gen.option(year)
      order <- Gen.option(Gen.oneOf(Filter.Order.values.toVector))
      scope <- Gen.oneOf(Filter.Scope.values.toVector)
      shown <- Gen.option(box)
    yield Filter(
      words = words,
      title = title,
      chips = chips,
      yearFrom = yearFrom,
      yearTo = yearTo,
      from = from,
      to = to,
      order = order,
      scope = scope,
      box = shown
    )

  test("a filter reads back from the address as it was written, normalised"):
    holds(Prop.forAll(filter)(shown => travelled(shown) == shown.normalised))

  test("writing is deterministic: the entries read back write the same entries"):
    holds(Prop.forAll(filter) { shown =>
      val written = hashed.entries(shown)
      hashed.entries(hashed.state(written)) == written
    })

  test("normalising is idempotent, and what the address gives is already normal"):
    holds(Prop.forAll(filter) { shown =>
      shown.normalised.normalised == shown.normalised && travelled(shown).normalised == travelled(shown)
    })

  test("a chip added before or after the round trip gives the same filter"):
    holds(Prop.forAll(filter, chip)((shown, added) => travelled(shown.adding(added)) == travelled(shown).adding(added)))

  test("a chip removed before or after the round trip gives the same filter"):
    holds(Prop.forAll(filter) { shown =>
      shown.chips.forall(removed => travelled(shown.removing(removed)) == travelled(shown).removing(removed))
    })

  test("a period preset commutes with the round trip"):
    holds(Prop.forAll(filter, Gen.option(year), Gen.option(year)) { (shown, start, end) =>
      travelled(shown.during(start = start, end = end)) == travelled(shown).during(start = start, end = end)
    })

  test("the query the page sends survives a reload of the address"):
    holds(Prop.forAll(filter) { shown =>
      Tuple.fromProductTyped(travelled(shown).asked(limit = None, offset = None)) ==
        Tuple.fromProductTyped(shown.normalised.asked(limit = None, offset = None))
    })

  test("adding a chip twice keeps it once, in its first place"):
    holds(Prop.forAll(filter, chip) { (shown, added) =>
      val twice = shown.adding(added).adding(added)
      twice == shown.adding(added) && twice.chips.count(_ == added) == 1
    })

  test("the box narrows the query only in view"):
    holds(Prop.forAll(filter, box) { (shown, framed) =>
      val anywhere = shown.framed(Some(framed)).scoped(Filter.Scope.Anywhere).asked(limit = None, offset = None)
      val inView = shown.framed(Some(framed)).scoped(Filter.Scope.InView).asked(limit = None, offset = None)
      anywhere.minLon.isEmpty && inView.minLon.contains(framed.west) && inView.maxLat.contains(framed.north)
    })

  test("panning the map changes what is asked only in view"):
    holds(Prop.forAll(filter, box, box) { (shown, one, other) =>
      val anywhere = shown.scoped(Filter.Scope.Anywhere)
      val inView = shown.scoped(Filter.Scope.InView)
      anywhere.framed(Some(one)).asking == anywhere.framed(Some(other)).asking &&
      (one == other || inView.framed(Some(one)).asking != inView.framed(Some(other)).asking)
    })

  test("what is asked sends the same query as the filter it comes from"):
    holds(Prop.forAll(filter) { shown =>
      Tuple.fromProductTyped(shown.asking.asked(limit = None, offset = None)) ==
        Tuple.fromProductTyped(shown.asked(limit = None, offset = None))
    })

  test("entries that are empty, unreadable or unknown are dropped, never guessed"):
    assertEquals(
      hashed.state(Hashed.entries("#tag=&from=abc&to=1e3&sort=nonsense&bbox=1,2&inView=yes&q=%20&zzz=1&open=about")),
      Filter.none
    )

  test("master's addresses read as master wrote them"):
    val read = hashed.state(Hashed.entries("#q=sea+peoples&tag=bronze&tag=collapse&author=Cline&from=-1300&to=-1100"))
    assertEquals(read.words, Filter.words("sea peoples"))
    assertEquals(
      read.chips,
      Vector(
        Filter.Chip.Tag(Search.Tag("bronze")),
        Filter.Chip.Tag(Search.Tag("collapse")),
        Filter.Chip.Author(Search.Author("Cline"))
      )
    )
    assertEquals((read.from, read.to), (Some(Year(-1300L)), Some(Year(-1100L))))

  test("a period written backwards is read in order"):
    assertEquals(
      hashed.state(Hashed.entries("#from=-500&to=-3500")).during(start = None, end = None),
      Filter.none
    )
    assertEquals(hashed.state(Hashed.entries("#from=-500&to=-3500")).from, Some(Year(-3500L)))
