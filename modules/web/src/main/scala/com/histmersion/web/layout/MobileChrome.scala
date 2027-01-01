package com.histmersion
package web.layout

import api.kernel.style.{Class, Token}
import kernel.boundary.dom.DomValue
import web.kernel.markup.Classes
import web.windows.{Desk, Px}

import com.raquo.laminar.api.L.*
import org.scalajs.dom.{window, Element, EventTarget, HTMLElement, PointerEvent}

final class MobileChrome(width: Signal[PageWidth], news: Signal[Boolean] = Val(false)):
  private val shown: Var[Option[Drawer]] = Var(None)
  private val timelineOpen: Var[Boolean] = Var(false)

  val drawer: Signal[Option[Drawer]] = shown.signal

  val timelineShown: Signal[Boolean] =
    width.combineWith(timelineOpen.signal).map((laidOut, open) => !laidOut.narrow || open).distinct

  def open(which: Drawer): Unit = shown.set(Some(which))

  def close(): Unit = shown.set(None)

  def toggle(which: Drawer): Unit = shown.update(current => if current.contains(which) then None else Some(which))

  def binders: Modifier[HtmlElement] = Seq(
    Classes.when(timelineShown, Class.TimelineOpen),
    width.distinct --> { laidOut =>
      timelineOpen.set(laidOut == PageWidth.Tablet)
      if !laidOut.narrow then close()
    },
    documentEvents(_.onKeyDown.useCapture).filter(Desk.closes) --> { event =>
      if shown.now().isDefined then
        event.preventDefault()
        close()
    },
    onUnmountCallback(_ => close())
  )

  def bar(search: HtmlElement, period: Signal[String], hidden: Signal[Int]): HtmlElement =
    div(
      Classes.of(Class.MobileBar),
      button(
        typ := "button",
        Classes.of(Class.Btn, Class.BtnIcon, Class.BtnToggle, Class.MbFilters),
        Classes.when(drawer.map(_.contains(Drawer.Filters)), Class.IsCurrent),
        aria.label := Drawer.Filters.title,
        title := Drawer.Filters.title,
        aria.expanded <-- drawer.map(_.contains(Drawer.Filters)),
        "☰",
        child.maybe <-- hidden.map(count => Option.when(count > 0)(span(Classes.of(Class.MbBadge), count.toString))),
        onClick --> (_ => toggle(Drawer.Filters))
      ),
      search,
      button(
        typ := "button",
        Classes.of(Class.Btn, Class.BtnToggle, Class.MbTimeline),
        Classes.when(timelineOpen.signal, Class.IsCurrent),
        aria.label := "Timeline",
        aria.expanded <-- timelineOpen.signal,
        title <-- timelineOpen.signal.map(open => if open then "Hide the timeline" else "Show the timeline"),
        span(Classes.of(Class.MbSpan), child.text <-- period.map(text => s"⏱ $text")),
        onClick --> (_ => timelineOpen.update(!_))
      ),
      button(
        typ := "button",
        Classes.of(Class.Btn, Class.BtnIcon, Class.BtnToggle, Class.MbMaptools),
        Classes.when(drawer.map(_.contains(Drawer.MapTools)), Class.IsCurrent),
        Classes.when(news, Class.HasNews),
        aria.label := Drawer.MapTools.title,
        title := Drawer.MapTools.title,
        aria.expanded <-- drawer.map(_.contains(Drawer.MapTools)),
        "◧",
        onClick --> (_ => toggle(Drawer.MapTools))
      )
    )

  def holding(which: Drawer, contents: Modifier[HtmlElement]*): HtmlElement =
    val gesture: Var[Option[Drawer.Gesture]] = Var(None)
    div(
      Classes.of(Class.Drawer, which.look),
      Classes.when(drawer.map(_.contains(which)), Class.IsOpen),
      role := "region",
      aria.label := which.title,
      div(
        Classes.of(Class.DrawerHead),
        span(Classes.of(Class.DrawerTitle), which.title),
        button(
          typ := "button",
          Classes.of(Class.Btn, Class.BtnIcon),
          aria.label := s"Close ${which.title}",
          title := s"Close ${which.title}",
          "✕",
          onClick --> (_ => close())
        )
      ),
      contents,
      inContext { element =>
        Seq(
          onPointerDown --> { event =>
            gesture.set(
              Option.when(shown.now().contains(which) && MobileChrome.starts(event))(MobileChrome.gesture(event))
            )
          },
          documentEvents(_.onPointerUp) --> { event =>
            gesture.now().filter(_.same(Drawer.PointerId.of(event.pointerId))).foreach { started =>
              gesture.set(None)
              val travel = started.travel(Desk.pointer(event))
              if shown.now().contains(which) && MobileChrome.swipe(element.ref).exists(which.edge.closes(travel, _))
              then close()
            }
          },
          documentEvents(_.onPointerCancel) --> { event =>
            if gesture.now().exists(_.same(Drawer.PointerId.of(event.pointerId))) then gesture.set(None)
          }
        )
      }
    )

  def scrim: HtmlElement =
    div(
      Classes.of(Class.DrawerScrim),
      Classes.when(drawer.map(_.isDefined), Class.IsOn),
      onClick --> (_ => close())
    )

  def edges: Seq[HtmlElement] = Drawer.values.toVector.map(edge)

  private def edge(which: Drawer): HtmlElement =
    val gesture: Var[Option[Drawer.Gesture]] = Var(None)
    div(
      Classes.of(Class.EdgeGrab, which.edge.look),
      aria.hidden := true,
      inContext { element =>
        Seq(
          onPointerDown --> { event =>
            if MobileChrome.primary(event) then
              element.ref.setPointerCapture(event.pointerId)
              gesture.set(Some(MobileChrome.gesture(event)))
          },
          onPointerUp --> { event =>
            gesture.now().filter(_.same(Drawer.PointerId.of(event.pointerId))).foreach { started =>
              gesture.set(None)
              val travel = started.travel(Desk.pointer(event))
              if MobileChrome.swipe(element.ref).exists(which.edge.opens(travel, _)) then open(which)
            }
          },
          onPointerCancel --> { event =>
            if gesture.now().exists(_.same(Drawer.PointerId.of(event.pointerId))) then gesture.set(None)
          }
        )
      }
    )

object MobileChrome:
  private val controls: String = "input, textarea, select, button, a, [contenteditable], [role=slider]"

  def primary(event: PointerEvent): Boolean = event.isPrimary && event.button == 0

  def starts(event: PointerEvent): Boolean = primary(event) && !event.defaultPrevented && !control(event.target)

  def gesture(event: PointerEvent): Drawer.Gesture =
    Drawer.Gesture(Drawer.PointerId.of(event.pointerId), Desk.pointer(event))

  private def control(target: EventTarget): Boolean = target match
    case element: Element => Option(element.closest(controls)).isDefined
    case _                => false

  def token[T](element: HTMLElement, named: Token)(using dom: DomValue[T]): Option[T] =
    dom.read(window.getComputedStyle(element).getPropertyValue(s"--${named.name}").trim).toOption

  def swipe(element: HTMLElement): Option[Drawer.Swipe] =
    token[Px](element, Token.SwipeLeast)
      .zip(token[Drawer.Ratio](element, Token.SwipeRatio))
      .map((least, ratio) => Drawer.Swipe(least, ratio))
