package com.histmersion
package web.map

import org.scalajs.dom

import scala.collection.mutable
import scala.scalajs.js

trait MarkerHandlers:
  def over(e: dom.MouseEvent): Unit = ()
  def out(e: dom.MouseEvent): Unit = ()
  def move(e: dom.MouseEvent): Unit = ()
  def click(e: dom.MouseEvent): Unit = ()
  def focus(e: dom.FocusEvent): Unit = ()
  def blur(e: dom.FocusEvent): Unit = ()
  def key(e: dom.KeyboardEvent): Unit = ()
