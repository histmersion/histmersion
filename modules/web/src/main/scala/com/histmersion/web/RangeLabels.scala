package com.histmersion
package web

import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.api.UiLabels
import com.histmersion.lint.{tolerated, LintRule}

object RangeLabels:
  type ElementSize = ElementSize.T
  object ElementSize extends Newtype[Double, Pure]
  type ScreenPixels = ScreenPixels.T
  object ScreenPixels extends Newtype[Double, Pure]

  val Pad = 3.0
  val Gap = 6.0

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def width(text: UiLabels.Text): ElementSize = ElementSize(text.value.length * 5.0)

  final case class Label(text: UiLabels.Text, x: ScreenPixels, w: ElementSize):
    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    def end: ScreenPixels = ScreenPixels(x.value + w.value)

  enum Placement:
    case Inside(from: Label, to: Label)
    case Outside(from: Label, to: Label)
    case Joined(label: Label)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def place(
      fromText: UiLabels.Text,
      toText: UiLabels.Text,
      x0: ScreenPixels,
      x1: ScreenPixels,
      barW: ElementSize
  ): Placement =
    val wf: Double = width(fromText).value
    val wt: Double = width(toText).value
    val a0: Double = x0.value
    val a1: Double = x1.value
    val bw: Double = barW.value
    if a0 + Pad + wf + Gap <= a1 - Pad - wt then
      Placement.Inside(
        Label(fromText, ScreenPixels(a0 + Pad), ElementSize(wf)),
        Label(toText, ScreenPixels(a1 - Pad - wt), ElementSize(wt))
      )
    else
      val fromX0 = math.max(0.0, a0 - Pad - wf)
      val toX0 = math.min(bw - wt, a1 + Pad)
      val (fromX, toX) =
        if fromX0 + wf + Gap <= toX0 then (fromX0, toX0)
        else if fromX0 == 0.0 then (fromX0, fromX0 + wf + Gap)
        else (toX0 - Gap - wf, toX0)
      if fromX >= 0.0 && toX + wt <= bw && fromX + wf + Gap <= toX then
        Placement.Outside(
          Label(fromText, ScreenPixels(fromX), ElementSize(wf)),
          Label(toText, ScreenPixels(toX), ElementSize(wt))
        )
      else
        val text = UiLabels.Text(shown"$fromText – $toText")
        val w: Double = width(text).value
        val x = ((a0 + a1) / 2 - w / 2).max(0.0).min(math.max(0.0, bw - w))
        Placement.Joined(Label(text, ScreenPixels(x), ElementSize(w)))
