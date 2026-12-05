package com.histmersion.web.kernel.markup

import com.histmersion.web.kernel.style.Class
import com.raquo.laminar.api.L.{div, render, Var}
import munit.FunSuite
import org.scalajs.dom.document

final class ClassesSuite extends FunSuite:
  test(
    "the classes reach the element by their stylesheet names, a toggled one and a bound set following their signals"
  ):
    val current = Var(false)
    val status = Var(Seq(Class.Status))
    val container = document.createElement("div")
    val _ = document.body.appendChild(container)
    val element = div(
      Classes.of(Class.Btn, Class.BtnToggle),
      Classes.when(current.signal, Class.IsCurrent),
      Classes.bound(status.signal)
    )
    val root = render(container, element)
    assertEquals(element.ref.className.split(" ").toSet, Set("btn", "btn--toggle", "status"))
    current.set(true)
    status.set(Seq(Class.Status, Class.StatusFailed))
    assertEquals(
      element.ref.className.split(" ").toSet,
      Set("btn", "btn--toggle", "is-current", "status", "status--failed")
    )
    current.set(false)
    assertEquals(element.ref.className.split(" ").toSet, Set("btn", "btn--toggle", "status", "status--failed"))
    val _ = root.unmount()
    val _ = document.body.removeChild(container)
