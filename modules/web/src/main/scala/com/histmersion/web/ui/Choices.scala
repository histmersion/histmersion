package com.histmersion
package web
package ui

import com.raquo.laminar.api.L.*
import com.histmersion.api.WireEnumValues

final case class Choices[E](all: Vector[E], spelling: E => WireEnumValues.Wire):

  private def text(choice: E): String = s"${spelling(choice)}"

  def read(chosen: String): Option[E] = all.find(c => text(c) == chosen)

  def options: Vector[HtmlElement] = all.map(c => option(value := text(c), text(c)))

  def bound(choice: Var[E]): Modifier[HtmlElement] =
    controlled(value <-- choice.signal.map(text), onChange.mapToValue --> (t => read(t).foreach(choice.set)))

object Choices:

  def of[E](all: Vector[E])(using wire: WireEnumValues[E]): Choices[E] = Choices(all, wire.wire)

  def optional[E](none: WireEnumValues.Wire, all: Vector[E])(using wire: WireEnumValues[E]): Choices[Option[E]] =
    Choices(None +: all.map(Some(_)), _.fold(none)(wire.wire))
