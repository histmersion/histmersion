package com.histmersion
package web.map

import org.scalajs.dom

import scala.scalajs.js
import com.histmersion.api.basemap.BasemapApi

trait PointTiles:
  def setTiles(template: Option[BasemapApi.TileTemplate]): Unit

  def features: Seq[TilePointFeature]

  def onChange(f: () => Unit): Subscription
  def notifying: Boolean

  def loaded: Boolean
