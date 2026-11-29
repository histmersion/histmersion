package com.histmersion
package web

import com.histmersion.web.map.*
import org.scalajs.dom

import scala.scalajs.js
import io.github.iltotore.iron.constraint.any.Pure

final case class Activation(keyboard: Activation.Keyboard, element: Option[dom.Element], latlng: Option[LatLon])

object Activation:
  enum Keyboard derives CanEqual:
    case Keyboard, Pointer
  object Keyboard:
    extension (keyboard: Keyboard) def keyboard: Boolean = keyboard == Keyboard
