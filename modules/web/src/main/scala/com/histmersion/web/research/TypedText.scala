package com.histmersion
package web.research

import api.kernel.style.Class
import web.explore.Delay
import web.explore.Delay.settled
import web.kernel.markup.Classes

import com.raquo.laminar.api.L.*

final class TypedText[A](
    shown: Signal[Option[A]],
    read: String => Option[A],
    write: A => String,
    commit: Option[A] => Unit,
    delay: Option[Delay]
)(using CanEqual[A, A]):
  private val typed: Var[String] = Var("")

  def field(label: String, hint: String): HtmlElement =
    input(
      typ := "search",
      Classes.of(Class.Field),
      aria.label := label,
      placeholder := hint,
      controlled(value <-- typed.signal, onInput.mapToValue --> typed.writer),
      shown --> (held =>
        if !TypedText.agrees(typed = read(typed.now()), held = held) then typed.set(held.fold("")(write))
      ),
      delay.fold(typed.signal.changes.distinct)(typed.signal.changes.distinct.settled) --> (text => commit(read(text)))
    )

object TypedText:
  def agrees[A](typed: Option[A], held: Option[A])(using CanEqual[A, A]): Boolean = typed == held
