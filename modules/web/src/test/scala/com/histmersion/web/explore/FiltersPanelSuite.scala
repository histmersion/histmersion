package com.histmersion
package web.explore

import api.kernel.time.Year
import api.library.sources.Source
import api.settings.instance.UiConfig
import web.widgets.StatusBadge

import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

final class FiltersPanelSuite extends FunSuite:
  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(300), property)
    assert(result.passed, result.status.toString)

  private val time =
    UiConfig.Time(min = Year(-12000L), max = Year(2026L), defaultFrom = Year(-3500L), defaultTo = Year(-500L))

  private def year(number: Long): Year = Filter.present[Year](number.toString).getOrElse(Year(1L))

  private val topic: Vector[Filter.Chip] = Filter.Chip.Field.Topics.chip("bronze age collapse").toVector
  private val status: Vector[Filter.Chip] = Filter.Chip.Field.Statuses.chip("foundational").toVector

  test("a typed year reads as master's year field does: BCE negative, CE or bare positive, never year 0"):
    assertEquals(Filter.typedYear("500 BCE"), Some(year(-500L)))
    assertEquals(Filter.typedYear(" 1,200 bc "), Some(year(-1200L)))
    assertEquals(Filter.typedYear("-500"), Some(year(-500L)))
    assertEquals(Filter.typedYear("530 CE"), Some(year(530L)))
    assertEquals(Filter.typedYear("AD 79"), Some(year(79L)))
    assertEquals(Filter.typedYear("1200"), Some(year(1200L)))
    assertEquals(Filter.typedYear("0"), None)
    assertEquals(Filter.typedYear("-5 CE"), None)
    assertEquals(Filter.typedYear("soon"), None)

  test("a year written as the field shows it reads back as the same year"):
    holds(Prop.forAll(Gen.choose(-12000L, 2026L).filter(_ != 0L)) { number =>
      Filter.typedYear(year(number).reckoned) == Some(year(number))
    })

  test("no filter is active at the defaults; each set filter is one active chip"):
    assertEquals(Filter.none.active(time), Vector.empty)
    assertEquals(
      Filter.none.during(start = Some(time.defaultFrom), end = Some(time.defaultTo)).active(time),
      Vector.empty
    )
    val set = Filter.none
      .searching(Filter.words("troy"))
      .during(start = Some(year(-2000L)), end = Some(year(-1000L)))
      .published(start = Some(year(1990L)), end = None)
    val chosen = set.addingAll(topic ++ status)
    assertEquals(chosen.active(time).size, 3 + topic.size + status.size)
    assertEquals(chosen.active(time).head.text, "2000 BCE–1000 BCE")

  test("removing an active chip removes that filter only, and clearing all leaves nothing active"):
    val chosen = Filter.none
      .searching(Filter.words("troy"))
      .during(start = Some(year(-2000L)), end = Some(year(-1000L)))
      .addingAll(topic ++ status)
    chosen.active(time).foreach { shown =>
      val left = chosen.dropping(shown, time).active(time)
      assertEquals(left.size, chosen.active(time).size - 1)
      assert(!left.contains(shown))
    }
    assertEquals(chosen.clearedAll.active(time), Vector.empty)

  test("clearing all keeps the sort, the scope and the map's box"):
    val ordered = Filter.none.sorted(Some(Filter.Order.Cited)).scoped(Filter.Scope.InView).adding(topic.head)
    assertEquals(ordered.clearedAll.order, Some(Filter.Order.Cited))
    assertEquals(ordered.clearedAll.scope, Filter.Scope.InView)

  test("a chip field's own chips are left out of its suggestions' scope"):
    val chosen = Filter.none.addingAll(topic ++ status)
    assertEquals(chosen.without(Filter.Chip.Field.Topics).chips, status)
    assertEquals(chosen.chipsOf(Filter.Chip.Field.Statuses), status)

  test("More filters opens by itself when a filter behind it is set"):
    assert(!FiltersPanel.moreSet(Filter.none.adding(topic.head)))
    assert(FiltersPanel.moreSet(Filter.none.adding(status.head)))
    assert(FiltersPanel.moreSet(Filter.none.published(start = Some(year(2000L)), end = None)))

  test("a status chip reads as the status's word with its mark"):
    assertEquals(ChipField.shown(Filter.Chip.Field.Statuses, "foundational"), "Foundational")
    assertEquals(status.headOption.flatMap(ChipField.mark), Some(Source.Status.Foundational))
    Source.Status.values.foreach(each => assertEquals(StatusBadge.read(StatusBadge.wire(each)), Some(each)))
    assertEquals(Source.Status.values.map(StatusBadge.mark).distinct.length, Source.Status.values.length)
