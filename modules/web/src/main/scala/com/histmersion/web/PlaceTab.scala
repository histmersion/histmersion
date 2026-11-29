package com.histmersion
package web

import scala.scalajs.js
import io.github.iltotore.iron.constraint.any.Pure

enum PlaceTab(val label: PlaceTab.Label) derives CanEqual:
  case Explore extends PlaceTab(PlaceTab.Label("Explore"))
  case Library extends PlaceTab(PlaceTab.Label("Library"))
  case Research extends PlaceTab(PlaceTab.Label("Research"))
  case Settings extends PlaceTab(PlaceTab.Label("Settings"))

object PlaceTab:
  type Label = Label.T
  object Label extends Newtype[String, Pure]
