package com.histmersion
package web.kernel.map

import api.kernel.style.Token
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure
import org.scalajs.dom.{window, Element}

type MapColour = MapColour.T

object MapColour extends Newtype[String, Pure]:
  def of(token: Token, at: Element): MapColour =
    carry(window.getComputedStyle(at).getPropertyValue(s"--${token.name}").trim)

  extension (colour: MapColour)
    def paint: JsValue = JsValue.Text(unwrap(colour))
    def css: String = unwrap(colour)
