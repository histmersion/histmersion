package com.histmersion
package web

import com.histmersion.web.map.*
import org.scalajs.dom
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

object PinRules:
  enum ChosenNow derives CanEqual:
    case ChosenNow, ChosenBefore
  object ChosenNow:
    extension (chosenNow: ChosenNow) def chosenNow: Boolean = chosenNow == ChosenNow
  type ElementSize = ElementSize.T
  object ElementSize extends Newtype[Double, Pure]
  type KeyName = KeyName.T
  object KeyName extends Newtype[String, Pure]
  type ScreenPixels = ScreenPixels.T
  object ScreenPixels extends Newtype[Double, Pure]:
    def centreX(box: dom.DOMRect): ScreenPixels = ScreenPixels(box.left + box.width / 2)
    def centreY(box: dom.DOMRect): ScreenPixels = ScreenPixels(box.top + box.height / 2)
    def pointerX(event: dom.MouseEvent): ScreenPixels = ScreenPixels(event.clientX)
    def pointerY(event: dom.MouseEvent): ScreenPixels = ScreenPixels(event.clientY)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def dismisses(key: KeyName): Boolean = key.value == "Escape" || key.value == "Esc"

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def activates(key: KeyName): Boolean = key.value == "Enter" || key.value == " "

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def pinAfterClick(chosenNow: ChosenNow): Boolean = chosenNow.chosenNow

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def inView(
      x: ScreenPixels,
      y: ScreenPixels,
      left: ScreenPixels,
      top: ScreenPixels,
      w: ElementSize,
      h: ElementSize
  ): Option[(ScreenPixels, ScreenPixels)] =
    Option.when(x.value >= 0 && y.value >= 0 && x.value <= w.value && y.value <= h.value)(
      (ScreenPixels(left.value + x.value), ScreenPixels(top.value + y.value))
    )
