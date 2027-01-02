package com.histmersion
package web.explore.timeline

import api.kernel.operation.Permission
import api.kernel.style.{Class, Token}
import api.kernel.time.Year
import api.library.search.{Histogram, SearchOperations}
import api.settings.{Change, Field, SettingsOperations, Write, Written}
import api.settings.instance.UiConfig
import kernel.boundary.dom.DomValue
import kernel.boundary.dom.DomValue.writeProperty
import web.explore.{Delay, Filter, PeriodPresets, PeriodRamp, Playback, Regions}
import web.explore.Delay.settled
import web.explore.results.Sidebar
import web.kernel.entitlement.{Allowed, Entitlements}
import web.kernel.map.MapColour
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Loaded, Request}
import web.widgets.{ContextMenu, Icon}
import web.windows.Px

import com.raquo.laminar.api.L.*
import org.scalajs.dom.{window, Element, HTMLElement, MouseEvent}

final class Timeline(
    filter: Signal[Filter],
    refine: (Filter => Filter) => Unit,
    transport: Fetcher,
    config: UiConfig,
    held: Entitlements,
    playhead: Var[Option[Playback]]
)(using Allowed[Permission.LibraryRead])
    extends ContextMenu.Actions[Unit, Timeline.Act]:
  private val limits: Interval.Limits = Interval.Limits.configured(config.time)
  private val interval: Signal[Interval] =
    filter.map(Timeline.shownIn(config, limits)).distinct
  private val overview = Request.of(SearchOperations, SearchOperations.Timeline, transport)
  private val detail = Request.of(SearchOperations, SearchOperations.Timeline, transport)
  private val stripWidth: Var[Px] = Var(Px.of(0))
  private val eachBucket: Var[Option[Px]] = Var(None)
  private val hovered: Var[Option[Curve.Point]] = Var(None)
  private val dragging: Var[Option[(Fraction, Fraction)]] = Var(None)
  private val handled: Var[Option[Timeline.Drag]] = Var(None)
  private val playing: Var[Boolean] = Var(false)
  private val paused: Var[Boolean] = Var(false)
  private val window: Var[Option[Interval]] = Var(None)
  private val speed: Var[Timeline.Speed] = Var(Timeline.Speed.Normal)
  private val folded: Var[Boolean] = Var(false)
  private val drawn: Var[Curve] = Var(Curve(Vector.empty))
  private val previewed: Var[Option[Interval]] = Var(None)
  private val ramp: Var[PeriodRamp] = Var(PeriodRamp(Vector.empty))
  private val wheeled: EventBus[Interval] = new EventBus[Interval]
  private val shownInterval: Signal[Interval] =
    interval.combineWith(previewed.signal).map(Timeline.previewing).distinct
  private val lock: Var[Timeline.Lock] = Var(Timeline.Lock.Free)
  private val current: Var[Option[Interval]] = Var(None)
  private val startedAt: Var[Option[Interval]] = Var(None)
  private val starting: Option[Request[Write, Written]] =
    held
      .allowed[Permission.SettingsWrite]
      .map(allowed => Request.of(SettingsOperations, SettingsOperations.Save, transport)(using allowed))
  private val presets: Option[PeriodPresets^{this}] =
    held.allowed[Permission.CatalogueRead].map { allowed =>
      PeriodPresets(
        held,
        transport,
        filter
          .combineWith(interval)
          .map((shown, years) => Timeline.spanned(shown, years)),
        (from, to) => if free then refine(_.during(start = Some(from), end = Some(to)))
      )(using allowed)
    }

  val menu: ContextMenu[Unit, Timeline.Act]^{this} = ContextMenu(this)

  def entries(thing: Unit): Vector[ContextMenu.Entry[Timeline.Act]] =
    current
      .now()
      .fold(Vector.empty)(shown =>
        Timeline.actions(
          lock = lock.now(),
          shown = shown,
          startable = starting.isDefined,
          keepable = presets.exists(_.keepable)
        )
      )

  def run(chosen: Timeline.Act): Unit = chosen match
    case Timeline.Act.ToggleLock    => locking(lock.now().toggled)
    case Timeline.Act.StartAt(from) =>
      starting.foreach { request =>
        startedAt.set(Some(from))
        request.run(Timeline.startWrite(from))
      }
    case Timeline.Act.Keep(shown) => presets.foreach(_.keep(Timeline.label(shown)))

  private def locking(chosen: Timeline.Lock): Unit =
    lock.set(chosen)
    previewed.set(None)
    handled.set(None)
    dragging.set(None)
    if chosen == Timeline.Lock.Locked then stop()

  private def stop(): Unit =
    playing.set(false)
    paused.set(false)
    window.set(None)
    playhead.set(None)

  private def pressed(): Unit =
    if playing.now() then
      playing.set(false)
      paused.set(true)
    else
      paused.set(false)
      playing.set(true)

  private def free: Boolean = lock.now() == Timeline.Lock.Free

  private val detailCurve: Signal[Curve] =
    detail.state
      .combineWith(shownInterval)
      .map((loaded, shown) =>
        Curve.of(loaded.shown.fold(Vector.empty[Bar])(histogram => Bar.of(shown, histogram.buckets)))
      )
  private val overviewCurve: Signal[Curve] =
    overview.state.map(loaded => Curve.of(loaded.shown.fold(Vector.empty[Bar])(h => Bar.of(limits.whole, h.buckets))))

  def element: HtmlElement =
    sectionTag(
      Classes.of(Class.Timeline),
      Classes.when(folded.signal, Class.IsFolded),
      Classes.when(lock.signal.map(_ == Timeline.Lock.Locked), Class.IsLocked),
      aria.label := "Timeline",
      menu.element,
      menu.on(Timeline.menuTitle, ()),
      interval --> (shown => current.set(Some(shown))),
      onMountCallback { context =>
        measure(context.thisNode.ref)
        ramp.set(PeriodRamp.read(PeriodRamp.tokens.map(token => MapColour.of(token, context.thisNode.ref).css)))
      },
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
      div(
        Classes.of(Class.TlOverview),
        div(Classes.of(Class.TlOvWindow), strip(overviewCurve, Timeline.overviewRamp), overviewSelection),
        overviewLabels,
        inContext(element =>
          Seq(
            onPointerDown.compose(_.filter(_ => free).withCurrentValueOf(interval)) --> { (event, shown) =>
              element.ref.setPointerCapture(event.pointerId)
              val at = Timeline.fraction(element.ref, event)
              val whole = limits.whole
              val grip = Timeline.grip(element.ref)
              val chosen = Timeline.Drag.of(
                at = at,
                start = whole.place(shown.start).clipped,
                end = whole.place(shown.end).clipped,
                grip = grip
              )
              chosen match
                case Timeline.Drag.Outside(_) =>
                  commit(shown.centred(whole.at(at), limits))
                  handled.set(None)
                case grabbed @ (Timeline.Drag.StartHandle(_) | Timeline.Drag.EndHandle(_) | Timeline.Drag.Pan(_)) =>
                  handled.set(Some(grabbed))
            },
            onPointerMove.compose(_.withCurrentValueOf(interval)) --> { (event, shown) =>
              handled.now().foreach { grabbed =>
                previewed.set(Some(grabbed.moved(Timeline.fraction(element.ref, event), shown, limits)))
              }
            },
            onPointerUp --> { _ =>
              handled.now().foreach(_ => previewed.now().foreach(commit))
              handled.set(None)
            },
            onPointerCancel --> (_ => handled.set(None))
          )
        )
      ),
      div(
        Classes.of(Class.TlDetail),
        strip(detailCurve, Timeline.detailRamp),
        marks,
        band,
        hoverDot,
        hover,
        onMouseLeave --> (_ => hovered.set(None)),
        inContext(element =>
          Seq(
            detailCurve --> drawn.writer,
            onMouseMove --> { event =>
              hovered.set(drawn.now().nearest(Timeline.fraction(element.ref, event)).filter(Timeline.counted))
            },
            onWheel.preventDefault.compose(_.filter(_ => free).withCurrentValueOf(shownInterval)) --> {
              (event, shown) =>
                val zoom = if event.deltaY > 0 then Interval.Zoom.Out else Interval.Zoom.In
                val next = shown.zoomed(zoom = zoom, anchor = Timeline.fraction(element.ref, event), limits = limits)
                previewed.set(Some(next))
                wheeled.emit(next)
            },
            onPointerDown.filter(_ => free) --> { event =>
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
      ),
      lockNote,
      starting.fold(emptyNode)(startNote),
      controls
    )

  private def lockNote: HtmlElement =
    div(
      Classes.of(Class.TlLockNote),
      Classes.when(lock.signal.map(_ == Timeline.Lock.Free), Class.IsHidden),
      role := "status",
      Icon.Lock.element,
      span("The timeline is locked"),
      button(
        typ := "button",
        Classes.of(Class.Btn, Class.BtnSm),
        "Unlock",
        onClick --> (_ => locking(Timeline.Lock.Free))
      )
    )

  private def startNote(request: Request[Write, Written]): HtmlElement =
    p(
      Classes.bound(request.state.map(Sidebar.statusClasses)),
      Classes.when(request.state.map(_ == Loaded.Idle), Class.IsHidden),
      aria.live := "polite",
      child.text <-- request.state.combineWith(startedAt.signal).map(Timeline.startLine)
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

  private def commit(chosen: Interval): Unit =
    if free then refine(_.during(start = Some(chosen.from), end = Some(chosen.to)))

  private def controls: HtmlElement =
    div(
      Classes.of(Class.TlCtl),
      div(
        Classes.of(Class.BtnGroup, Class.TlCtlStart),
        button(
          typ := "button",
          Classes.of(Class.Btn, Class.BtnToggle),
          Classes.when(playing.signal, Class.IsCurrent),
          aria.pressed <-- playing.signal.map(_.toString),
          disabled <-- lock.signal.map(_ == Timeline.Lock.Locked),
          title <-- playing.signal.map(on => if on then "Pause the playback" else "Play the span year by year"),
          child.text <-- playing.signal.combineWith(paused.signal).map(Timeline.playWords),
          onClick --> (_ => pressed())
        ),
        button(
          typ := "button",
          Classes.of(Class.Btn),
          Classes.when(window.signal.map(_.isEmpty), Class.IsHidden),
          title := "Stop and show the whole span again",
          aria.label := "stop and reset",
          "⏹ Stop",
          onClick --> (_ => stop())
        ),
        select(
          Classes.of(Class.Field),
          aria.label := "playback speed",
          title := "How fast the playback moves",
          Timeline.Speed.values.toVector.map(each =>
            option(value := each.wire, each.words, selected <-- speed.signal.map(_ == each))
          ),
          onChange.mapToValue --> (wire => Timeline.Speed.read(wire).foreach(speed.set))
        ),
        span(
          Classes.of(Class.Muted),
          aria.label := "playback year",
          child.text <-- window.signal.map(_.fold("")(shown => shown.from.reckoned))
        )
      ),
      span(Classes.of(Class.TlSpan), aria.live := "polite", child.text <-- shownInterval.map(Timeline.label)),
      div(
        Classes.of(Class.BtnGroup, Class.TlCtlEnd),
        role := "group",
        aria.label := "Time span",
        presets.fold(emptyNode)(_.element),
        menu.button(Timeline.menuTitle, ()),
        button(
          typ := "button",
          Classes.of(Class.Btn, Class.BtnGhost),
          title := "Show every year the timeline holds",
          "Show all time",
          onClick --> (_ => commit(limits.whole))
        ),
        button(
          typ := "button",
          Classes.of(Class.Btn, Class.BtnGhost),
          aria.expanded <-- folded.signal.map(!_),
          child.text <-- folded.signal.map(on => if on then "Show timeline ▴" else "Fold timeline ▾"),
          onClick --> (_ => folded.update(!_))
        ),
        span(
          Classes.of(Class.TlBadge),
          role := "status",
          child.maybe <-- detail.state.combineWith(overview.state).map(Timeline.failure).map(_.map(text => span(text)))
        )
      )
    )

  private def playback: Modifier[HtmlElement] =
    playing.signal
      .combineWith(speed.signal)
      .flatMapSwitch((on, pace) =>
        if on then Delay.ticking(Delay.seconds(config.mapTiles.playbackBucketSeconds).faster(pace.factor))
        else EventStream.empty
      )
      .withCurrentValueOf(interval, detail.state, speed.signal) --> { (_, shown, loaded, pace) =>
      val step = loaded.shown.fold(shown.length.scaled(0.1).atLeast(Astronomical.Length.one))(histogram =>
        Astronomical.Length.lift.rewrapped(histogram.bucket)
      )
      Interval.played(shown, step, window.now(), limits) match
        case Some(next) =>
          window.set(Some(next))
          playhead.set(Some(Timeline.playback(next, config, pace)))
        case None => stop()
    }

  private def strip(curve: Signal[Curve], gradient: String): SvgElement =
    svg.svg(
      Classes.drawn(Class.TlCurve),
      svg.viewBox := Curve.viewBox,
      svg.preserveAspectRatio := "none",
      aria.hidden := true,
      svg.defs(
        svg.linearGradient(
          svg.idAttr := gradient,
          Timeline.rampStops.map((offset, look) => svg.stop(svg.offsetAttr := offset, Classes.drawn(look)))
        )
      ),
      svg.path(Classes.drawn(Class.TlArea), svg.d <-- curve.map(_.area)),
      svg.path(Classes.drawn(Class.TlAreaLine), svg.d <-- curve.map(_.line))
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

  private def overviewLabels: HtmlElement =
    div(
      Classes.of(Class.TlOvLabels),
      aria.hidden := true,
      edgeLabel(shown => limits.whole.place(shown.start).clipped, _.from, Class.TlOvFrom),
      edgeLabel(shown => limits.whole.place(shown.end).clipped, _.to, Class.TlOvTo)
    )

  private def edgeLabel(at: Interval => Fraction, year: Interval => Year, look: Class): HtmlElement =
    span(
      Classes.of(Class.TlOvLabel, look),
      child.text <-- shownInterval.map(shown => year(shown).reckoned),
      inContext(element =>
        shownInterval --> (shown => element.ref.writeProperty(s"--${Token.BarLeft.name}", at(shown)))
      )
    )

  private def marks: HtmlElement =
    div(
      Classes.of(Class.TlMarks),
      aria.hidden := true,
      children <-- shownInterval.map(shown =>
        Timeline.minorMarks(shown).map(year => minorMark(shown, year)) ++
          Timeline.marked(shown).map(year => mark(shown, year))
      )
    )

  private def minorMark(shown: Interval, year: Astronomical): HtmlElement =
    span(
      Classes.of(Class.TlTickMinor),
      onMountCallback(context => context.thisNode.ref.writeProperty(s"--${Token.BarLeft.name}", shown.place(year)))
    )

  private def mark(shown: Interval, year: Astronomical): HtmlElement =
    span(
      Classes.of(Class.TlMark),
      year.historical.reckoned,
      onMountCallback(context => context.thisNode.ref.writeProperty(s"--${Token.BarLeft.name}", shown.place(year)))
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

  private def hoverDot: HtmlElement =
    div(
      Classes.of(Class.TlHoverDot),
      Classes.when(hovered.signal.map(_.isEmpty), Class.IsHidden),
      inContext(element =>
        hovered.signal.combineWith(ramp.signal) --> { (point, colours) =>
          point.foreach { shown =>
            element.ref.writeProperty(s"--${Token.BarLeft.name}", shown.middle)
            element.ref.writeProperty(s"--${Token.BarHeight.name}", shown.bar.height)
            colours
              .at(shown.middle.share)
              .foreach(colour => element.ref.writeProperty(s"--${Token.TlDot.name}", colour))
          }
        }
      )
    )

  private def hover: HtmlElement =
    div(
      Classes.of(Class.TlHover),
      Classes.when(hovered.signal.map(_.isEmpty), Class.IsHidden),
      child.text <-- hovered.signal.map(_.fold("")(shown => Timeline.hoverText(shown.bar))),
      inContext(element =>
        hovered.signal --> (_.foreach(shown => element.ref.writeProperty(s"--${Token.BarLeft.name}", shown.middle)))
      )
    )

object Timeline:
  enum Lock derives CanEqual:
    case Free, Locked

    def toggled: Lock = this match
      case Free   => Locked
      case Locked => Free

  enum Act derives CanEqual:
    case ToggleLock
    case StartAt(shown: Interval)
    case Keep(shown: Interval)

  def menuTitle: String = "Timeline actions"

  def spanned(shown: Filter, years: Interval): Filter =
    shown.during(start = shown.from.orElse(Some(years.from)), end = shown.to.orElse(Some(years.to)))

  def actions(lock: Lock, shown: Interval, startable: Boolean, keepable: Boolean): Vector[ContextMenu.Entry[Act]] =
    Vector(
      ContextMenu.Entry.Action(
        label = if lock == Lock.Locked then "Unlock the timeline" else "Lock the timeline",
        act = Act.ToggleLock,
        hint = None,
        pressed = Some(lock == Lock.Locked),
        enabled = true
      ),
      ContextMenu.Entry.Action(
        label = s"Start the timeline at ${label(shown)}",
        act = Act.StartAt(shown),
        hint = Some(
          if startable then "The years the timeline opens on, for everyone who opens Histmersion from this server"
          else "Only someone who may change the settings can choose where the timeline starts"
        ),
        pressed = None,
        enabled = startable
      ),
      ContextMenu.Entry.Action(
        label = "Add these years to my periods…",
        act = Act.Keep(shown),
        hint = Option.when(!keepable)("Only someone who may keep periods can add these years"),
        pressed = None,
        enabled = keepable
      )
    )

  def startKeys: (Field.Key, Field.Key) =
    (Field.Key("histmersion.ui.time.default-from"), Field.Key("histmersion.ui.time.default-to"))

  def startWrite(shown: Interval): Write =
    val (fromKey, toKey) = startKeys
    Write(
      changes = Vector(Change(fromKey, stored(shown.from)), Change(toKey, stored(shown.to))),
      version = None,
      literalConsent = Write.LiteralConsent(literal = false),
      reload = Write.Reload(literal = true)
    )

  private def stored(year: Year): Option[Change.Value] =
    summon[DomValue[Change.Value]].read(summon[DomValue[Year]].write(year)).toOption

  def startLine(saving: Loaded[Written], at: Option[Interval]): String =
    val years = at.fold("")(label)
    saving match
      case Loaded.Ready(_)       => s"The timeline opens on $years from the next visit on."
      case Loaded.Loading(_)     => s"Saving $years as the timeline's start…"
      case Loaded.Idle           => ""
      case Loaded.Failed(error)  => s"The start was not saved: ${Sidebar.problem(error)}"
      case Loaded.Unreachable(_) => "The start was not saved: the server does not answer."
      case Loaded.Garbled        => "The start was not saved: the server's answer could not be read."

  def playWords(playing: Boolean, paused: Boolean): String =
    if playing then "⏸ Pause" else if paused then "▶ Resume" else "▶ Play"

  def playback(window: Interval, config: UiConfig, pace: Speed): Playback =
    val years = Regions.Signed.of(window.to) - Regions.Signed.of(window.from) + 1
    val tick = Delay.seconds(config.mapTiles.playbackBucketSeconds).faster(pace.factor).millis
    Playback(
      window = Regions(from = window.from, to = window.to),
      fadeYears = Playback.fadeYears(
        windowYears = years,
        fadeMillis = Delay.seconds(config.events.localFadeSeconds).millis,
        tickMillis = tick
      ),
      regionalFadeYears = Playback.fadeYears(
        windowYears = years,
        fadeMillis = Delay.seconds(config.events.regionalFadeSeconds).millis,
        tickMillis = tick
      )
    )

  enum Speed(val factor: Double, val wire: String, val words: String) derives CanEqual:
    case VerySlow extends Speed(0.25, "0.25×", "Very slow")
    case Slow extends Speed(0.5, "0.5×", "Slow")
    case Normal extends Speed(1.0, "1×", "Normal speed")
    case Fast extends Speed(2.0, "2×", "Fast")
    case VeryFast extends Speed(4.0, "4×", "Very fast")

  object Speed:
    def read(wire: String): Option[Speed] = values.find(_.wire == wire.trim)

  def middle: Fraction = Fraction.ratio(part = 1.0, whole = 2.0)

  def overviewRamp: String = "tl-ov-ramp"

  def detailRamp: String = "tl-dt-ramp"

  def marksMost: Int = 6

  def marked(shown: Interval): Vector[Astronomical] =
    val room = Fraction.ratio(part = 0.95, whole = 1.0)
    Astronomical
      .marks(first = shown.start, end = shown.end, most = marksMost)
      .filter(year => shown.place(year) <= room)

  def minorMarks(shown: Interval): Vector[Astronomical] =
    val majors = marked(shown).toSet
    Astronomical
      .marks(first = shown.start, end = shown.end, most = marksMost * minorPerMajor)
      .filter(year => !majors.contains(year) && shown.place(year).share <= 1.0)

  def minorPerMajor: Int = 5

  def failure[A, B](detail: Loaded[A], overview: Loaded[B]): Option[String] =
    def failed(loaded: Loaded[?]): Boolean = loaded match
      case Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => true
      case Loaded.Idle | Loaded.Loading(_) | Loaded.Ready(_)         => false
    Option.when(failed(detail) || failed(overview))("counts unavailable")

  def rampStops: Vector[(String, Class)] = Vector(
    "0%" -> Class.TlRamp0,
    "25%" -> Class.TlRamp1,
    "50%" -> Class.TlRamp2,
    "75%" -> Class.TlRamp3,
    "100%" -> Class.TlRamp4
  )

  def counted(point: Curve.Point): Boolean = point.bar.height.share > 0.0

  def previewing(committed: Interval, preview: Option[Interval]): Interval = preview.getOrElse(committed)

  def shownIn(config: UiConfig, limits: Interval.Limits)(shown: Filter): Interval =
    Interval.of(from = shown.from, to = shown.to, fallback = config.time, limits = limits)

  def label(shown: Interval): String = Year.span(start = Some(shown.from), end = Some(shown.to))

  def hoverText(shown: Bar): String =
    val years =
      if shown.bucket.start == shown.bucket.end then shown.bucket.start.reckoned
      else s"${shown.bucket.start.reckoned}–${shown.bucket.end.reckoned}"
    s"$years: ${Sidebar.written(shown.bucket.count)} ${
        if Sidebar.written(shown.bucket.count) == "1" then "source"
        else "sources"
      }"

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

  def grip(element: Element): Fraction =
    Fraction.of(part = Px.of(gripPx), whole = Px.of(element.getBoundingClientRect().width))

  def gripPx: Double = 6.0

  def bucketWidth(element: HTMLElement): Option[Px] =
    val written = window.getComputedStyle(element).getPropertyValue(s"--${Token.TimelineBucketPx.name}").trim
    summon[DomValue[Px]].read(written).toOption

  enum Drag derives CanEqual:
    case StartHandle(from: Fraction)
    case EndHandle(from: Fraction)
    case Pan(from: Fraction)
    case Outside(at: Fraction)

    def moved(to: Fraction, shown: Interval, limits: Interval.Limits): Interval =
      val whole = limits.whole
      this match
        case StartHandle(_) => Interval.within(one = whole.at(to), other = shown.end, limits = limits)
        case EndHandle(_)   => Interval.within(one = shown.start, other = whole.at(to), limits = limits)
        case Pan(from)      =>
          val scale = whole.length.share(shown.length).share
          shown.panned(by = Fraction.ratio(part = (to - from).share * scale, whole = 1.0), limits = limits)
        case Outside(_) => shown

  object Drag:
    def of(at: Fraction, start: Fraction, end: Fraction, grip: Fraction): Drag =
      def near(edge: Fraction): Boolean = (at - edge).share.abs <= grip.share
      if near(start) then StartHandle(at)
      else if near(end) then EndHandle(at)
      else if start <= at && at <= end then Pan(at)
      else Outside(at)
