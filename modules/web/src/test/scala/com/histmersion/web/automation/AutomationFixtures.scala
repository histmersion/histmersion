package com.histmersion
package web.automation

import api.kernel.ApiKey
import kernel.boundary.dom.DomValue
import web.kernel.request.{Call, Fetcher}

import com.raquo.laminar.api.L.*
import org.scalajs.dom.{document, Element, HTMLElement}

object AutomationFixtures:
  def read[T](text: String)(using dom: DomValue[T]): T = dom.read(text).toOption.get

  def mounted(element: HtmlElement)(run: Element => Unit): Unit =
    val container = document.createElement("div")
    val _ = document.body.appendChild(container)
    val root = render(container, element)
    try run(container)
    finally
      val _ = root.unmount()
      val _ = document.body.removeChild(container)

  def buttons(container: Element): Vector[HTMLElement] =
    val found = container.querySelectorAll("button")
    Vector.tabulate(found.length)(found(_)).collect { case button: HTMLElement => button }

  def button(container: Element, label: String): Option[HTMLElement] = buttons(container).find(_.textContent == label)

  final class Recording(answer: Call => (Int, String)) extends Fetcher:
    val calls: Var[Vector[Call]] = Var(Vector.empty)
    def open(key: ApiKey): EventStream[Fetcher.Answer] = EventStream.empty
    def send(call: Call): EventStream[Fetcher.Answer] =
      calls.update(_ :+ call)
      val (status, body) = answer(call)
      EventStream.fromValue(Fetcher.Answer.Answered(status, body))
