package com.histmersion
package web.kernel.markup

import api.kernel.style.Class

import com.raquo.laminar.api.L.*

final class Confirmation(action: String, question: String, act: () => Unit):
  private val asking: Var[Boolean] = Var(false)

  def element: HtmlElement =
    span(
      Classes.of(Class.Confirm),
      child <-- asking.signal.map(if _ then confirming else offering)
    )

  private def offering: HtmlElement =
    button(typ := "button", Classes.of(Class.Btn), action, onClick --> (_ => asking.set(true)))

  private def confirming: HtmlElement =
    span(
      Classes.of(Class.Confirm),
      role := "group",
      aria.label := question,
      span(question),
      button(
        typ := "button",
        Classes.of(Class.Btn, Class.BtnDanger),
        action,
        onClick --> { _ =>
          asking.set(false)
          act()
        }
      ),
      button(
        typ := "button",
        Classes.of(Class.Btn),
        "Keep it",
        onMountFocus,
        onClick --> (_ => asking.set(false)),
        onKeyDown.filter(_.key == "Escape").stopPropagation --> (_ => asking.set(false))
      )
    )
