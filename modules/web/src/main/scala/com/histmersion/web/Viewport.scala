package com.histmersion
package web

import com.histmersion.api.instance.UiConfig
import com.raquo.laminar.api.L.*
import org.scalajs.dom

import scala.util.Try
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

object Viewport:
  type MediaQuery = MediaQuery.T
  object MediaQuery extends Newtype[String, Pure]

  type ModeWidth = ModeWidth.T
  @tolerated(LintRule.G9Prefix, "pending G9 (namespaces, not prefixes)")
  object ModeWidth extends Newtype[Double, Pure]
  type ModeHeight = ModeHeight.T
  @tolerated(LintRule.G9Prefix, "pending G9 (namespaces, not prefixes)")
  object ModeHeight extends Newtype[Double, Pure]

  enum Mode(val wire: Mode.Wire) derives CanEqual:
    case Narrow extends Mode(Mode.Wire("narrow"))
    case Tablet extends Mode(Mode.Wire("narrow"))
    case Wide extends Mode(Mode.Wire("wide"))

  object Mode:
    type Wire = Wire.T
    object Wire extends Newtype[String, Pure]

  @tolerated(LintRule.BooleanParam, "pending ADR 0027 (a state is an enum, not a Boolean)")
  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def mode(
      width: ModeWidth,
      height: ModeHeight,
      coarsePointer: Boolean,
      maxWidth: UiConfig.NarrowMaxWidthPx,
      maxHeight: UiConfig.NarrowMaxHeightPx,
      tabletMaxWidth: UiConfig.TabletMaxWidthPx
  ): Mode =
    if width.value <= maxWidth.value || (coarsePointer && height.value <= maxHeight.value) then Mode.Narrow
    else if width.value <= tabletMaxWidth.value then Mode.Tablet
    else Mode.Wide

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def query(maxWidth: UiConfig.NarrowMaxWidthPx, maxHeight: UiConfig.NarrowMaxHeightPx): MediaQuery =
    MediaQuery(s"(max-width: ${maxWidth.value}px), (max-height: ${maxHeight.value}px) and (pointer: coarse)")

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def tabletQuery(tabletMaxWidth: UiConfig.TabletMaxWidthPx): MediaQuery = MediaQuery(
    s"(max-width: ${tabletMaxWidth.value}px)"
  )

  private val current = Var(Mode.Wide)

  val modeSignal: Signal[Mode] = current.signal.distinct
  val narrow: Signal[Boolean] = current.signal.map(_ != Mode.Wide)
  def narrowNow: Boolean = current.now() != Mode.Wide
  def tabletNow: Boolean = current.now() == Mode.Tablet

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(LintRule.UnnamedBoolean, "pending ADR 0027 (a Boolean argument is passed by name)")
  def init(ui: UiConfig): Unit =
    def apply(m: Mode): Unit =
      current.set(m)
      val root = dom.document.documentElement
      root.setAttribute("data-layout", m.wire.value)
      if m == Mode.Tablet then root.setAttribute("data-tablet", "") else root.removeAttribute("data-tablet")
    val queries = Try(
      (
        dom.window.matchMedia(query(ui.narrowMaxWidthPx, ui.narrowMaxHeightPx).value),
        dom.window.matchMedia(tabletQuery(ui.tabletMaxWidthPx).value)
      )
    ).toOption
    queries match
      case Some((phone, tablet)) =>
        def now(): Mode = if phone.matches then Mode.Narrow else if tablet.matches then Mode.Tablet else Mode.Wide
        apply(now())
        phone.addEventListener("change", (_: dom.Event) => apply(now()))
        tablet.addEventListener("change", (_: dom.Event) => apply(now()))
      case None =>
        val coarse = Try(dom.window.matchMedia("(pointer: coarse)").matches).getOrElse(false)
        apply(
          mode(
            ModeWidth(dom.window.innerWidth),
            ModeHeight(dom.window.innerHeight),
            coarse,
            ui.narrowMaxWidthPx,
            ui.narrowMaxHeightPx,
            ui.tabletMaxWidthPx
          )
        )
