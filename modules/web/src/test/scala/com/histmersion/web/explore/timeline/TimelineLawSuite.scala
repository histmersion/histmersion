package com.histmersion
package web.explore.timeline

import api.kernel.time.Year
import api.library.search.Histogram
import api.settings.{Change, Field, Write}
import api.settings.instance.UiConfig
import web.explore.{Delay, Filter}
import web.kernel.request.Loaded
import web.widgets.ContextMenu
import web.windows.Px

import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

import scala.math.floorMod

final class TimelineLawSuite extends FunSuite:
  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(300), property)
    assert(result.passed, result.status.toString)

  private val time =
    UiConfig.Time(min = Year(-12000L), max = Year(2026L), defaultFrom = Year(-3500L), defaultTo = Year(-500L))
  private val limits = Interval.Limits.configured(time)

  private def year(number: Long): Year = Filter.present[Year](number.toString).getOrElse(Year(1L))

  private def count(number: Int): Histogram.Count =
    Filter.present[Histogram.Count](number.toString).getOrElse(Histogram.Count(0))

  private def slots(number: Int): Slots =
    Slots.configured(Filter.present[UiConfig.Limit](number.toString).getOrElse(UiConfig.Limit(1)))

  private val historical: Gen[Long] = Gen.choose(-12000L, 2026L).filter(_ != 0L)

  private val interval: Gen[Interval] =
    for
      one <- historical
      other <- historical
    yield Interval.of(from = Some(year(one)), to = Some(year(other)), fallback = time, limits = limits)

  private val fraction: Gen[Fraction] =
    Gen.choose(0, 1000).map(part => Fraction.of(part = Px.of(part.toDouble), whole = Px.of(1000.0)))

  private def inside(shown: Interval): Boolean =
    !shown.start.before(limits.start) && !limits.end.before(shown.end) && shown.length.positive

  test("astronomical and historical years are a bijection with no year 0 (bug #153)"):
    holds(Prop.forAll(historical) { number =>
      val shown = year(number)
      Astronomical.of(shown).historical == shown && Astronomical.of(shown).historical != Year(0L)
    })

  test("the conversion keeps the order of years, and 1 BCE is next to 1 CE"):
    holds(Prop.forAll(historical, historical) { (one, other) =>
      Astronomical.of(year(one)).before(Astronomical.of(year(other))) == (one < other)
    })
    assertEquals(Astronomical.of(Year(-1L)).until(Astronomical.of(Year(1L))), Astronomical.Length.one)

  test("a span across year 0 counts the years that exist"):
    val shown = Interval.of(from = Some(Year(-2L)), to = Some(Year(2L)), fallback = time, limits = limits)
    assertEquals(shown.from, Year(-2L))
    assertEquals(shown.to, Year(2L))
    assertEquals(Timeline.label(shown), "2 BCE–2 CE")
    assertEquals(shown.start.until(shown.end), Astronomical.Length.one.scaled(4.0))

  test("the bucket width is round and never asks for more buckets than allowed"):
    holds(Prop.forAll(interval, Gen.choose(1, 3000), Gen.choose(2, 3000)) { (shown, room, most) =>
      val width =
        Astronomical.Length.bucket(first = shown.start, last = shown.last, slots = slots(room), most = slots(most))
      Astronomical.Length.isRound(width) &&
      Astronomical.bucketsHeld(first = shown.start, last = shown.last, width = width) <= most.toLong
    })

  test("more room never gives wider buckets"):
    holds(Prop.forAll(interval, Gen.choose(1, 1500), Gen.choose(1, 1500), Gen.choose(2, 3000)) {
      (shown, one, other, most) =>
        val narrow = Astronomical.Length.bucket(
          first = shown.start,
          last = shown.last,
          slots = slots(one.min(other)),
          most = slots(most)
        )
        val wide = Astronomical.Length.bucket(
          first = shown.start,
          last = shown.last,
          slots = slots(one.max(other)),
          most = slots(most)
        )
        summon[Ordering[Astronomical.Length]].lteq(wide, narrow)
    })

  test("the page counts buckets as the server does"):
    val shown = Interval.of(from = Some(Year(-3500L)), to = Some(Year(-500L)), fallback = time, limits = limits)
    val hundred = Astronomical.Length.one.scaled(100.0)
    assertEquals(Astronomical.bucketsHeld(first = shown.start, last = shown.last, width = hundred), 31L)
    val across = Interval.of(from = Some(Year(-150L)), to = Some(Year(150L)), fallback = time, limits = limits)
    assertEquals(Astronomical.bucketsHeld(first = across.start, last = across.last, width = hundred), 4L)

  private def served(low: Long, high: Long, width: Long): Vector[Histogram.Bucket] =
    val first = low - floorMod(low, width)
    val skipped = if width == 1L && low < 0L && high > 0L then 1 else 0
    Vector.tabulate(((high - first) / width + 1).toInt - skipped) { index =>
      val raw = first + index * width
      val coordinate = if width == 1L && low < 0L && raw >= 0L then raw + 1 else raw
      val start = if coordinate == 0L then 1L else coordinate
      val end = if coordinate + width - 1 == 0L then -1L else coordinate + width - 1
      Histogram.Bucket(start = year(start), end = year(end), count = count(index % 7))
    }

  test("the server's buckets never hold year 0, and the page draws every one of them"):
    holds(Prop.forAll(historical, historical, Gen.oneOf(1L, 2L, 5L, 10L, 100L, 1000L)) { (one, other, width) =>
      val low = one.min(other)
      val high = one.max(other)
      val shown = Interval.of(from = Some(year(low)), to = Some(year(high)), fallback = time, limits = limits)
      val buckets = served(low = low, high = high, width = width)
      buckets.forall(bucket => bucket.start != Year(0L) && bucket.end != Year(0L)) &&
      Bar.of(shown, buckets).map(_.bucket.start) == buckets.map(_.start) &&
      Bar.of(shown, buckets).map(_.bucket.end) == buckets.map(_.end)
    })

  test("across the era boundary, the bar ending in 1 BCE meets the bar starting in 1 CE"):
    val shown = Interval.of(from = Some(Year(-20L)), to = Some(Year(19L)), fallback = time, limits = limits)
    val bars = Bar.of(shown, served(low = -20L, high = 19L, width = 10L))
    assertEquals(
      bars.map(bar => (bar.bucket.start, bar.bucket.end)),
      Vector((Year(-20L), Year(-11L)), (Year(-10L), Year(-1L)), (Year(1L), Year(9L)), (Year(10L), Year(19L)))
    )
    assertEquals(bars.lift(1).map(_.right), bars.lift(2).map(_.left))
    val years = Bar.of(
      Interval.of(from = Some(Year(-2L)), to = Some(Year(2L)), fallback = time, limits = limits),
      served(low = -2L, high = 2L, width = 1L)
    )
    assertEquals(years.map(_.bucket.start), Vector(Year(-2L), Year(-1L), Year(1L), Year(2L)))
    assertEquals(years.lift(1).map(_.right), years.lift(2).map(_.left))
    assertEquals(years.headOption.map(_.left), Some(Fraction.none))
    assertEquals(years.lastOption.map(_.right), Some(Fraction.whole))

  test("bars cover the span edge to edge, in order, without gaps or overlaps"):
    holds(Prop.forAll(historical, historical, Gen.oneOf(1L, 2L, 5L, 10L, 100L, 1000L)) { (one, other, width) =>
      val low = one.min(other)
      val high = one.max(other)
      val shown = Interval.of(from = Some(year(low)), to = Some(year(high)), fallback = time, limits = limits)
      val bars = Bar.of(shown, served(low = low, high = high, width = width))
      val touching = bars.zip(bars.drop(1)).forall((left, right) => left.right == right.left)
      val ordered =
        bars.forall(bar => Fraction.none <= bar.left && bar.left <= bar.right && bar.right <= Fraction.whole)
      bars.headOption.forall(_.left == Fraction.none) && bars.lastOption.forall(_.right == Fraction.whole) &&
      touching && ordered && bars.forall(bar => bar.height <= Fraction.whole)
    })

  test("the pointer finds the bar under it"):
    val shown = Interval.of(from = Some(Year(-100L)), to = Some(Year(99L)), fallback = time, limits = limits)
    val bars = Bar.of(shown, served(low = -100L, high = 99L, width = 100L))
    assertEquals(bars.size, 2)
    assertEquals(Bar.under(bars, Fraction.none).map(_.bucket.start), Some(Year(-100L)))
    assertEquals(bars.lift(1).flatMap(second => Bar.under(bars, second.left)).map(_.bucket.start), Some(Year(1L)))
    assertEquals(Bar.under(bars, Fraction.whole), None)

  test("every gesture keeps the span inside the limits and at least a year long"):
    def moved(shown: Interval, gesture: (Int, Fraction, Fraction)): Interval =
      val (kind, one, other) = gesture
      kind match
        case 0 => shown.panned(by = one, limits = limits)
        case 1 => shown.panned(by = Fraction.none - one, limits = limits)
        case 2 => shown.zoomed(zoom = Interval.Zoom.In, anchor = one, limits = limits)
        case 3 => shown.zoomed(zoom = Interval.Zoom.Out, anchor = one, limits = limits)
        case 4 => shown.selected(one = one, other = other, limits = limits)
        case 5 => shown.centred(on = limits.whole.at(one), limits = limits)
        case _ => shown.stepped(shown.length, limits).getOrElse(shown)
    val gesture = Gen.zip(Gen.choose(0, 6), fraction, fraction)
    holds(Prop.forAll(interval, Gen.listOf(gesture)) { (start, gestures) =>
      gestures.scanLeft(start)(moved).forall(inside)
    })

  test("a wheel gesture is previewed until it is committed, and the committed span shows once nothing is previewed"):
    holds(Prop.forAll(interval, Gen.listOf(Gen.zip(Gen.oneOf(Interval.Zoom.In, Interval.Zoom.Out), fraction))) {
      (committed, wheel) =>
        val steps =
          wheel.scanLeft(committed)((shown, step) => shown.zoomed(zoom = step._1, anchor = step._2, limits))
        Timeline.previewing(committed, None) == committed && steps.forall(inside) &&
        steps.forall(previewed => Timeline.previewing(committed, Some(previewed)) == previewed)
    })

  test("panning keeps the length, and zooming out then in restores it"):
    holds(Prop.forAll(interval, fraction, fraction) { (shown, by, at) =>
      val roomy = summon[Ordering[Astronomical.Length]]
        .lteq(shown.length.scaled(2.0), limits.start.until(limits.end))
      shown.panned(by = by, limits = limits).length == shown.length &&
      (!roomy || shown
        .zoomed(zoom = Interval.Zoom.Out, anchor = at, limits = limits)
        .zoomed(zoom = Interval.Zoom.In, anchor = at, limits = limits)
        .length == shown.length)
    })

  test("a span written to the filter reads back as the same span"):
    holds(Prop.forAll(interval) { shown =>
      Interval.of(from = Some(shown.from), to = Some(shown.to), fallback = time, limits = limits) == shown
    })

  test("playing stops at the end of time"):
    val last = Interval.of(from = Some(Year(2000L)), to = Some(Year(2026L)), fallback = time, limits = limits)
    assertEquals(last.stepped(last.length, limits), None)

  test("playback walks the chosen span step by step, from its start, and stops after its last step"):
    val span = Interval.of(from = Some(Year(-1300L)), to = Some(Year(-1271L)), fallback = time, limits = limits)
    val step = Astronomical.Length.one.scaled(10.0)
    val first = Interval.played(span, step, None, limits)
    assertEquals(first.map(window => (window.from, window.to)), Some((Year(-1300L), Year(-1291L))))
    val second = Interval.played(span, step, first, limits)
    assertEquals(second.map(window => (window.from, window.to)), Some((Year(-1290L), Year(-1281L))))
    val third = Interval.played(span, step, second, limits)
    assertEquals(third.map(window => (window.from, window.to)), Some((Year(-1280L), Year(-1271L))))
    assertEquals(Interval.played(span, step, third, limits), None)
    holds(Prop.forAll(interval, Gen.choose(1, 500)) { (shown, years) =>
      val walked = Iterator
        .iterate(Interval.played(shown, Astronomical.Length.one.scaled(years.toDouble), None, limits))(
          _.flatMap(at => Interval.played(shown, Astronomical.Length.one.scaled(years.toDouble), Some(at), limits))
        )
        .take(20)
        .flatten
        .toVector
      walked.forall(window => shown.holds(window.start) && shown.holds(window.last))
    })

  test("the play button reads Play, then Pause while playing, then Resume once paused"):
    assertEquals(Timeline.playWords(playing = false, paused = false), "▶ Play")
    assertEquals(Timeline.playWords(playing = true, paused = false), "⏸ Pause")
    assertEquals(Timeline.playWords(playing = false, paused = true), "▶ Resume")

  test("the playback speeds read back from their option values, slowest first, and faster ticks sooner"):
    assertEquals(
      Timeline.Speed.values.toVector.map(each => Timeline.Speed.read(each.wire)),
      Timeline.Speed.values.toVector.map(Some(_))
    )
    assertEquals(Timeline.Speed.read("3×"), None)
    val tick = Delay.seconds(UiConfig.Interval(2.0))
    val millis = Timeline.Speed.values.toVector.map(each => tick.faster(each.factor).millis)
    assertEquals(millis, millis.sorted.reverse)
    assertEquals(tick.faster(Timeline.Speed.Normal.factor).millis, 2000)
    assertEquals(Timeline.Speed.Normal.words, "Normal speed")

  private def bronze: Interval =
    Interval.of(from = Some(Year(-3000L)), to = Some(Year(-1200L)), fallback = time, limits = limits)

  test("the timeline's menu locks and unlocks it, and offers its years as the start and as one of my periods"):
    val free = Timeline.actions(lock = Timeline.Lock.Free, shown = bronze, startable = true, keepable = true)
    assertEquals(
      free.collect { case ContextMenu.Entry.Action(label, act, _, pressed, enabled) => (label, act, pressed, enabled) },
      Vector(
        ("Lock the timeline", Timeline.Act.ToggleLock, Some(false), true),
        ("Start the timeline at 3000 BCE–1200 BCE", Timeline.Act.StartAt(bronze), None, true),
        ("Add these years to my periods…", Timeline.Act.Keep(bronze), None, true)
      )
    )
    val locked = Timeline.actions(lock = Timeline.Lock.Locked, shown = bronze, startable = false, keepable = false)
    assertEquals(
      locked.collect { case ContextMenu.Entry.Action(label, _, hint, pressed, enabled) =>
        (label, hint.isDefined, pressed, enabled)
      },
      Vector(
        ("Unlock the timeline", false, Some(true), true),
        ("Start the timeline at 3000 BCE–1200 BCE", true, None, false),
        ("Add these years to my periods…", true, None, false)
      )
    )
    assertEquals(Timeline.Lock.values.toVector.map(_.toggled.toggled), Timeline.Lock.values.toVector)
    assertEquals(Timeline.Lock.Free.toggled, Timeline.Lock.Locked)

  test("the years kept as my period are the filter's own, else the years the timeline shows"):
    val chosen = Filter.none.during(start = Some(Year(-1200L)), end = Some(Year(-1100L)))
    assertEquals(Timeline.spanned(chosen, bronze).from, Some(Year(-1200L)))
    assertEquals(Timeline.spanned(chosen, bronze).to, Some(Year(-1100L)))
    assertEquals(Timeline.spanned(Filter.none, bronze).from, Some(bronze.from))
    assertEquals(Timeline.spanned(Filter.none, bronze).to, Some(bronze.to))

  test("starting the timeline at its years writes both default years and reloads the settings"):
    val write = Timeline.startWrite(bronze)
    val (fromKey, toKey) = Timeline.startKeys
    assertEquals(
      write.changes.map(change => (change.key, change.value)),
      Vector(fromKey -> Some(Change.Value("-3000")), toKey -> Some(Change.Value("-1200")))
    )
    assertEquals(fromKey, Field.Key("histmersion.ui.time.default-from"))
    assertEquals(write.version, None)
    assertEquals(write.reload, Write.Reload(literal = true))
    assertEquals(Timeline.startLine(Loaded.Idle, Some(bronze)), "")
    assertEquals(
      Timeline.startLine(Loaded.Loading(None), Some(bronze)),
      "Saving 3000 BCE–1200 BCE as the timeline's start…"
    )
    assertEquals(
      Timeline.startLine(Loaded.Unreachable(None), Some(bronze)),
      "The start was not saved: the server does not answer."
    )

  test("the detail strip's minor ticks fall between its labelled marks, inside the span"):
    val shown = Interval.of(from = Some(Year(-1300L)), to = Some(Year(-1100L)), fallback = time, limits = limits)
    val majors = Timeline.marked(shown)
    val minors = Timeline.minorMarks(shown)
    assert(minors.nonEmpty, minors)
    assert(minors.forall(year => !majors.contains(year)), minors)
    assert(minors.forall(year => shown.place(year).share >= 0.0 && shown.place(year).share <= 1.0), minors)

  test("the badge says the counts are unavailable once either strip's request fails"):
    assertEquals(Timeline.failure[Int, Int](Loaded.Ready(1), Loaded.Ready(1)), None)
    assertEquals(Timeline.failure[Int, Int](Loaded.Loading(None), Loaded.Idle), None)
    assertEquals(Timeline.failure[Int, Int](Loaded.Unreachable(None), Loaded.Ready(1)), Some("counts unavailable"))
    assertEquals(Timeline.failure[Int, Int](Loaded.Ready(1), Loaded.Garbled), Some("counts unavailable"))
