package com.histmersion
package web.map
import com.histmersion.util.problem.Problem

import org.scalajs.dom

import scala.scalajs.js
import io.github.iltotore.iron.constraint.any.Pure

trait MapEngine:
  def probe(): Capabilities

  def unsupported(c: Capabilities): Option[Problem] = None

  def create(el: dom.HTMLElement, maxZoom: MapEngine.MaxZoom, pixelRatio: Option[MapEngine.PixelRatio]): MapSurface

object MapEngine:
  type MaxZoom = MaxZoom.T
  object MaxZoom extends Newtype[Double, Pure]:
    def fromEngine(engineZoom: Double, shift: Double): MaxZoom = MaxZoom(engineZoom + shift)
  type PixelRatio = PixelRatio.T
  object PixelRatio extends Newtype[Double, Pure]
