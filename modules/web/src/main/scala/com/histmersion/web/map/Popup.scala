package com.histmersion
package web.map

import org.scalajs.dom

import scala.scalajs.js

trait Popup:
  def close(): Unit
  def isOpen: Boolean
  def element: Option[dom.HTMLElement]
