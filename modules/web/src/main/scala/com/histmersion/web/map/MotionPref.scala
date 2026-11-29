package com.histmersion
package web.map

import com.raquo.laminar.api.L.*
import org.scalajs.dom

import scala.scalajs.js
import scala.util.Try
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

object MotionPref:
  enum SystemReduced derives CanEqual:
    case Reduced, Full
  object SystemReduced:
    extension (systemReduced: SystemReduced) def reduced: Boolean = systemReduced == Reduced
  enum Animates derives CanEqual:
    case Animates, Still
  object Animates:
    extension (animates: Animates) def animates: Boolean = animates == Animates
  enum HeldBySystem derives CanEqual:
    case Held, Free
  object HeldBySystem:
    extension (heldBySystem: HeldBySystem) def held: Boolean = heldBySystem == Held

  val Query = "(prefers-reduced-motion: reduce)"

  private var choiceNow: MapMotion = MapMotion.System
  private var systemNow: SystemReduced = SystemReduced.Full
  private var installed = false
  private val state: Var[(MapMotion, SystemReduced)] = Var((MapMotion.System, SystemReduced.Full))

  def install(): Unit =
    if !installed then
      installed = true
      if js.typeOf(js.Dynamic.global.window) != "undefined" &&
        js.typeOf(dom.window.asInstanceOf[js.Dynamic].matchMedia) == "function"
      then
        Try(dom.window.matchMedia(Query)).toOption.filter(_ != null).foreach { mq =>
          systemNow = (if mq.matches then SystemReduced.Reduced else SystemReduced.Full)
          val listener: js.Function1[js.Dynamic, Unit] = e => {
            systemNow = (if e.matches.asInstanceOf[Boolean] then SystemReduced.Reduced else SystemReduced.Full);
            changed()
          }
          val d = mq.asInstanceOf[js.Dynamic]
          // Safari before 14 knows only the older addListener
          if js.typeOf(d.addEventListener) == "function" then d.addEventListener("change", listener)
          else d.addListener(listener)
        }
      changed()

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def choose(m: MapMotion): Unit =
    install()
    choiceNow = m
    changed()

  def choice: MapMotion = choiceNow

  def systemReduced: Boolean = { install(); systemNow.reduced }

  def animate(): Boolean = { install(); MapMotion.animates(choice, systemNow) }

  val animates: Signal[Animates] =
    state.signal.map((m, r) => (if MapMotion.animates(m, r) then Animates.Animates else Animates.Still))

  val heldBySystem: Signal[HeldBySystem] =
    state.signal.map((m, r) => (if MapMotion.heldBySystem(m, r) then HeldBySystem.Held else HeldBySystem.Free))

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  private[web] def systemChanged(reduced: SystemReduced): Unit =
    installed = true
    systemNow = reduced
    changed()

  @tolerated(LintRule.UnnamedBoolean, "pending ADR 0027 (a Boolean argument is passed by name)")
  private def changed(): Unit =
    state.set((choiceNow, systemNow))
    if js.typeOf(js.Dynamic.global.document) != "undefined" then
      Try(dom.document.documentElement.setAttribute("data-map-motion", MapMotion.attribute(animate())))
