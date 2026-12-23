package com.histmersion
package web.explore.timeline

import api.kernel.operation.Permission
import api.kernel.style.{Class, Token}
import api.library.search.{Histogram, SearchOperations}
import api.settings.instance.UiConfig
import kernel.boundary.dom.DomValue
import kernel.boundary.dom.DomValue.writeProperty
import web.explore.{Delay, Filter}
import web.explore.Delay.settled
import web.explore.results.Sidebar
import web.kernel.entitlement.Allowed
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Request}
import web.windows.Px

import com.raquo.laminar.api.L.*
import org.scalajs.dom.{window, Element, HTMLElement, MouseEvent}

final class Timeline(
    filter: Signal[Filter],
    refine: (Filter => Filter) => Unit,
    transport: Fetcher,
    config: UiConfig
)(using Allowed[Permission.LibraryRead]):
  private val limits: Interval.Limits = Interval.Limits.configured(config.time)
  private val interval: Signal[Interval] =
    filter.map(Timeline.shownIn(config, limits)).distinct
  private val overview = Request.of(SearchOperations, SearchOperations.Timeline, transport)
  private val detail = Request.of(SearchOperations, SearchOperations.Timeline, transport)
  private val stripWidth: Var[Px] = Var(Px.of(0))
  private val eachBucket: Var[Option[Px]] = Var(None)
  private val hovered: Var[Option[(Fraction, Bar)]] = Var(None)
  private val dragging: Var[Option[(Fraction, Fraction)]] = Var(None)
  private val playing: Var[Boolean] = Var(false)
  private val folded: Var[Boolean] = Var(false)
  private val drawn: Var[Vector[Bar]] = Var(Vector.empty)
  private val previewed: Var[Option[Interval]] = Var(None)
  private val wheeled: EventBus[Interval] = new EventBus[Interval]
  private val shownInterval: Signal[Interval] =
    interval.combineWith(previewed.signal).map(Timeline.previewing).distinct

  private val detailBars: Signal[Vector[Bar]] =
    detail.state
      .combineWith(shownInterval)
      .map((loaded, shown) => loaded.shown.fold(Vector.empty[Bar])(histogram => Bar.of(shown, histogram.buckets)))
  private val overviewBars: Signal[Vector[Bar]] =
    overview.state.map(_.shown.fold(Vector.empty[Bar])(h => Bar.of(limits.whole, h.buckets)))

  def element: HtmlElement =
    sectionTag(
      Classes.of(Class.Timeline),
      Classes.when(folded.signal, Class.IsFolded),
      aria.label := "Timeline",
      onMountCallback(context => measure(context.thisNode.ref)),
      inContext(element => windowEvents(_.onResize) --> (_ => measure(element.ref))),
      filter.combineWith(stripWidth.signal, eachBucket.signal).distinct --> { (shown, width, each) =>
        askDetail(shown, width, each)
      },
      filter.map(_.during(start = None, end = None)).combineWith(stripWidth.signal, eachBucket.signal).distinct --> {
        (shown, width, each) => askOverview(shown, width, each)
      },
      playback,
      interval --> (_ => previewed.set(None)),
      wheeled.events.settled(Delay.configured(config.debounce.reloadMs)) --> commit,
      head,
      div(
        Classes.of(Class.TlOverview),
        strip(overviewBars, Class.TlBars),
        overviewSelection,
        inContext(element =>
          onClick.compose(_.withCurrentValueOf(interval)) --> { (event, shown) =>
            commit(shown.centred(limits.whole.at(Timeline.fraction(element.ref, event)), limits))
          }
        )
      ),
      div(
        Classes.of(Class.TlDetail),
        strip(detailBars, Class.TlBars),
        band,
        hover,
        onMouseLeave --> (_ => hovered.set(None)),
        inContext(element =>
          Seq(
            detailBars --> drawn.writer,
            onMouseMove --> { event =>
              val at = Timeline.fraction(element.ref, event)
              hovered.set(Bar.under(drawn.now(), at).map(found => (at, found)))
            },
            onWheel.preventDefault.compose(_.withCurrentValueOf(shownInterval)) --> { (event, shown) =>
              val zoom = if event.deltaY > 0 then Interval.Zoom.Out else Interval.Zoom.In
              val next = shown.zoomed(zoom = zoom, anchor = Timeline.fraction(element.ref, event), limits = limits)
              previewed.set(Some(next))
              wheeled.emit(next)
            },
            onPointerDown --> { event =>
              element.ref.setPointerCapture(event.pointerId)
              val at = Timeline.fraction(element.ref, event)
              dragging.set(Some((at, at)))
            },
            onPointerMove --> (event =>
              dragging.update(_.map((start, _) => (start, Timeline.fraction(element.ref, event))))
            ),
            onPointerUp.compose(_.withCurrentValueOf(shownInterval)) --> { (_, shown) =>
              dragging.now().foreach { (start, end) =>
                if start != end then commit(shown.selected(one = start, other = end, limits = limits))
              }
              dragging.set(None)
            },
            onPointerCancel --> (_ => dragging.set(None)),
            lostPointerCapture --> (_ => dragging.set(None))
          )
        )
      )
    )

  private def measure(element: HTMLElement): Unit =
    stripWidth.set(Px.of(element.getBoundingClientRect().width))
    eachBucket.set(Timeline.bucketWidth(element))

  private def slots(width: Px, each: Option[Px]): Slots =
    each.fold(Slots.configured(config.maxBuckets))(px => Slots.across(width = width, each = px))

  private def askDetail(shown: Filter, width: Px, each: Option[Px]): Unit =
    detail.run(asked(shown, Timeline.shownIn(config, limits)(shown), slots(width, each)))

  private def askOverview(shown: Filter, width: Px, each: Option[Px]): Unit =
    overview.run(asked(shown, limits.whole, slots(width, each)))

  private def asked(shown: Filter, covered: Interval, room: Slots): Histogram.Asked =
    val bucket = Astronomical.Length.bucket(
      first = covered.start,
      last = covered.last,
      slots = room,
      most = Slots.configured(config.maxBuckets)
    )
    Timeline.asked(shown, covered, bucket)

  private def commit(chosen: Interval): Unit = refine(_.during(start = Some(chosen.from), end = Some(chosen.to)))

  private def head: HtmlElement =
    div(
      Classes.of(Class.Toolbar, Class.TlHead),
      div(
        Classes.of(Class.BtnGroup),
        button(
          typ := "button",
          Classes.of(Class.Btn, Class.BtnToggle),
          Classes.when(playing.signal, Class.IsCurrent),
          aria.pressed <-- playing.signal.map(_.toString),
          child.text <-- playing.signal.map(on => if on then "Stop" else "Play"),
          onClick --> (_ => playing.update(!_))
        )
      ),
      span(Classes.of(Class.TlSpan), child.text <-- shownInterval.map(Timeline.label)),
      div(
        Classes.of(Class.BtnGroup),
        zoomButton(Interval.Zoom.In, glyph = "+", label = "Zoom in"),
        zoomButton(Interval.Zoom.Out, glyph = "−", label = "Zoom out"),
        button(typ := "button", Classes.of(Class.Btn), "All", onClick --> (_ => commit(limits.whole))),
        button(
          typ := "button",
          Classes.of(Class.Btn, Class.BtnToggle),
          aria.expanded <-- folded.signal.map(!_),
          child.text <-- folded.signal.map(on => if on then "Unfold" else "Fold"),
          onClick --> (_ => folded.update(!_))
        )
      )
    )

  private def zoomButton(zoom: Interval.Zoom, glyph: String, label: String): HtmlElement =
    button(
      typ := "button",
      Classes.of(Class.Btn, Class.BtnIcon),
      aria.label := label,
      title := label,
      glyph,
      onClick.compose(_.sample(shownInterval)) --> (shown =>
        commit(shown.zoomed(zoom = zoom, anchor = Timeline.middle, limits = limits))
      )
    )

  private def playback: Modifier[HtmlElement] =
    playing.signal
      .flatMapSwitch(on =>
        if on then Delay.ticking(Delay.seconds(config.mapTiles.playbackBucketSeconds)) else EventStream.empty
      )
      .withCurrentValueOf(interval, detail.state) --> { (_, shown, loaded) =>
      val step = loaded.shown.fold(shown.length.scaled(0.1).atLeast(Astronomical.Length.one))(histogram =>
        Astronomical.Length.lift.rewrapped(histogram.bucket)
      )
      shown.stepped(step, limits).fold(playing.set(false))(commit)
    }

  private def strip(bars: Signal[Vector[Bar]], look: Class): HtmlElement =
    div(Classes.of(look), children <-- bars.map(_.zipWithIndex).split(_._2)((_, _, placed) => bar(placed.map(_._1))))

  private def bar(placed: Signal[Bar]): HtmlElement =
    div(
      Classes.of(Class.TlBar),
      inContext(element =>
        placed --> { shown =>
          element.ref.writeProperty(s"--${Token.BarLeft.name}", shown.left)
          element.ref.writeProperty(s"--${Token.BarWidth.name}", shown.width)
          element.ref.writeProperty(s"--${Token.BarHeight.name}", shown.height)
        }
      )
    )

  private def overviewSelection: HtmlElement =
    div(
      Classes.of(Class.TlSelection),
      inContext(element =>
        shownInterval --> { shown =>
          val whole = limits.whole
          element.ref.writeProperty(s"--${Token.BarLeft.name}", whole.place(shown.start).clipped)
          element.ref
            .writeProperty(s"--${Token.BarWidth.name}", (whole.place(shown.end) - whole.place(shown.start)).clipped)
        }
      )
    )

  private def band: HtmlElement =
    div(
      Classes.of(Class.TlBand),
      Classes.when(dragging.signal.map(_.isEmpty), Class.IsHidden),
      inContext(element =>
        dragging.signal --> (_.foreach { (start, end) =>
          val left = if start <= end then start else end
          val right = if start <= end then end else start
          element.ref.writeProperty(s"--${Token.BarLeft.name}", left.clipped)
          element.ref.writeProperty(s"--${Token.BarWidth.name}", (right - left).clipped)
        })
      )
    )

  private def hover: HtmlElement =
    div(
      Classes.of(Class.TlHover),
      Classes.when(hovered.signal.map(_.isEmpty), Class.IsHidden),
      child.text <-- hovered.signal.map(_.fold("")((_, shown) => Timeline.hoverText(shown))),
      inContext(element =>
        hovered.signal --> (_.foreach((at, _) => element.ref.writeProperty(s"--${Token.BarLeft.name}", at.clipped)))
      )
    )

object Timeline:
  def middle: Fraction = Fraction.ratio(part = 1.0, whole = 2.0)

  def previewing(committed: Interval, preview: Option[Interval]): Interval = preview.getOrElse(committed)

  def shownIn(config: UiConfig, limits: Interval.Limits)(shown: Filter): Interval =
    Interval.of(from = shown.from, to = shown.to, fallback = config.time, limits = limits)

  def label(shown: Interval): String = s"${shown.from.reckoned} – ${shown.to.reckoned}"

  def hoverText(shown: Bar): String =
    s"${shown.bucket.start.reckoned}–${shown.bucket.end.reckoned}: ${Sidebar.written(shown.bucket.count)}"

  def asked(shown: Filter, span: Interval, width: Astronomical.Length): Histogram.Asked =
    Histogram.Asked(
      by = None,
      unit = None,
      filter = shown.during(start = Some(span.from), end = Some(span.to)).asked(limit = None, offset = None),
      depth = None,
      asOf = None,
      samples = None,
      size = Some(Histogram.Width.lift.rewrapped(width))
    )

  def fraction(element: Element, event: MouseEvent): Fraction =
    val box = element.getBoundingClientRect()
    Fraction.of(part = Px.of(event.clientX - box.left), whole = Px.of(box.width)).clipped

  def bucketWidth(element: HTMLElement): Option[Px] =
    val written = window.getComputedStyle(element).getPropertyValue(s"--${Token.TimelineBucketPx.name}").trim
    summon[DomValue[Px]].read(written).toOption
