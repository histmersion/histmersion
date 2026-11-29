package com.histmersion
package web

import hearth.kindlings.optics.syntax.*

import com.histmersion.web.LabelPlacement.{Pt, Rect}
import com.histmersion.lint.{tolerated, LintRule}

object LabelMotion:

  val SmoothSec = 0.18

  val FadeSec = 0.22

  val GrowFrom = 0.6

  val ZoomFollow = 0.3

  val RestPx = 0.05

  def damp(x: Double, v: Double, target: Double, dt: Double, smooth: Double = SmoothSec): (Double, Double) =
    if dt <= 0 then (x, v)
    else
      val omega = 2.0 / smooth
      val k = omega * dt
      val e = 1.0 / (1.0 + k + 0.48 * k * k + 0.235 * k * k * k)
      val change = x - target
      val temp = (v + omega * change) * dt
      val nv = (v - omega * temp) * e
      val nx = target + (change + temp) * e
      if (target - x > 0) == (nx > target) then (target, 0.0) else (nx, nv)

  final case class Motion(p: Pt, vx: Double, vy: Double):
    @tolerated(LintRule.BooleanParam, "pending ADR 0027 (a state is an enum, not a Boolean)")
    def toward(target: Pt, dt: Double, reduced: Boolean): Motion =
      if reduced then Motion(target, 0, 0)
      else
        val (x, vx1) = damp(p.x, vx, target.x, dt)
        val (y, vy1) = damp(p.y, vy, target.y, dt)
        Motion(Pt(x, y), vx1, vy1)

    def within(inner: Rect): Motion =
      if inner.isEmpty || inner.contains(p) then this else this.modify(_.p).setTo(inner.clamp(p))

    def restsAt(target: Pt, scale: Double): Boolean =
      math.abs(p.x - target.x) * scale < RestPx && math.abs(p.y - target.y) * scale < RestPx &&
        math.abs(vx) * scale < RestPx && math.abs(vy) * scale < RestPx

  object Motion:
    def at(p: Pt): Motion = Motion(p, 0, 0)

  @tolerated(LintRule.BooleanParam, "pending ADR 0027 (a state is an enum, not a Boolean)")
  def fade(a: Double, shown: Boolean, dt: Double): Double =
    val step = if FadeSec <= 0 then 1.0 else dt / FadeSec
    if shown then math.min(1.0, a + step) else math.max(0.0, a - step)

  @tolerated(LintRule.BooleanParam, "pending ADR 0027 (a state is an enum, not a Boolean)")
  def appearScale(a: Double, reduced: Boolean): Double =
    if reduced then 1.0
    else
      val e = 1 - (1 - a) * (1 - a)
      GrowFrom + (1 - GrowFrom) * e

  @tolerated(LintRule.BooleanParam, "pending ADR 0027 (a state is an enum, not a Boolean)")
  def zoomScale(zoom: Double, settled: Double, reduced: Boolean): Double =
    if reduced then 1.0 else math.pow(2, (zoom - settled) * ZoomFollow)

  @tolerated(LintRule.BooleanParam, "pending ADR 0027 (a state is an enum, not a Boolean)")
  def rebase(s: Double, before: Double, after: Double, reduced: Boolean): Double =
    if reduced || before <= 0 || after <= 0 then 1.0 else s * before / after
