package com.histmersion
package web

import com.histmersion.web.map.*
import org.scalajs.dom

import scala.scalajs.js
import io.github.iltotore.iron.constraint.any.Pure

enum Shape(val cls: Shape.Cls):
  case Diamond extends Shape(Shape.Cls("diamond"))
  case Circle extends Shape(Shape.Cls("circle"))
  case Square extends Shape(Shape.Cls("square"))
  case Photo extends Shape(Shape.Cls("photo"))

object Shape:
  type Cls = Cls.T
  object Cls extends Newtype[String, Pure]
