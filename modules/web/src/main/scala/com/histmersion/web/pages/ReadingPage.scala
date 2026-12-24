package com.histmersion
package web.pages

import api.kernel.operation.Permission
import api.kernel.problem.Problem
import api.kernel.style.Class
import api.settings.{Field, Page as SettingsPage, SettingsOperations}
import api.settings.instance.{InstanceOperations, Session}
import kernel.boundary.dom.DomValue
import web.kernel.entitlement.{Allowed, Entitlements}
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Loaded, Request}
import web.shell.{Shell, Theme}
import web.windows.Desk

import com.raquo.laminar.api.L.*
import org.scalajs.dom.{document, Element, KeyboardEvent, MouseEvent}

final class ReadingPage(transport: Fetcher, reveal: Element => Unit):
  private val session: Request[Unit, Session] =
    Request.bootstrap(InstanceOperations, InstanceOperations.Session, transport)
  private val width: Var[TextWidth] = Var(TextWidth.Reading)
  private val current: Var[Option[MatchNav.Index]] = Var(None)

  private val entitlements: Signal[Entitlements] =
    session.state.map(_.shown.fold(Entitlements.none)(Shell.entitlements))

  def element: HtmlElement =
    div(
      Classes.of(Class.PageTools, Class.Toolbar),
      role := "toolbar",
      aria.label := "Page",
      child <-- entitlements.map(_.allowed[Permission.SettingsRead]).distinctBy(_.isDefined).map {
        case Some(reading) => widths(using reading)
        case None          => emptyNode
      },
      width.signal --> ReadingPage.shown,
      documentEvents(_.onKeyDown).filter(ReadingPage.advances) --> (_ => advance()),
      documentEvents(_.onClick).filter(ReadingPage.nextLink) --> { event =>
        event.preventDefault()
        advance()
      },
      onMountCallback(_ => session.run(()))
    )

  private def widths(using Allowed[Permission.SettingsRead]): HtmlElement =
    val read = Request.of(SettingsOperations, SettingsOperations.Read, transport)
    val themed = Request.of(SettingsOperations, SettingsOperations.Read, transport)
    div(
      Classes.of(Class.BtnGroup),
      role := "group",
      aria.label := "Text width",
      read.state --> {
        case Loaded.Ready(page) => width.set(TextWidth.chosen(page))
        case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
      },
      themed.state --> {
        case Loaded.Ready(page) => Theme.shown(Theme.chosen(page))
        case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
      },
      onMountCallback(_ => themed.run(Some(Theme.key))),
      child <-- entitlements.map(_.allowed[Permission.SettingsWrite]).distinctBy(_.isDefined).map {
        case Some(writing) => choices(read)(using writing)
        case None          => emptyNode
      },
      onMountCallback(_ => read.run(Some(TextWidth.key)))
    )

  private def choices(read: Request[Option[Field.Key], SettingsPage])(using
      Allowed[Permission.SettingsWrite]
  ): HtmlElement =
    val save = Request.of(SettingsOperations, SettingsOperations.Save, transport)
    div(
      Classes.of(Class.BtnGroup),
      TextWidth.values.toVector.map(choice =>
        button(
          Classes.of(Class.Btn, Class.BtnToggle),
          typ := "button",
          choice.label,
          Classes.when(width.signal.map(_ == choice), Class.IsCurrent),
          aria.pressed <-- width.signal.map(chosen => (chosen == choice).toString),
          onClick --> { _ =>
            width.set(choice)
            save.run(TextWidth.write(choice))
          }
        )
      ),
      child <-- save.state.map {
        case Loaded.Ready(_) | Loaded.Idle | Loaded.Loading(_) => emptyNode
        case Loaded.Failed(error)                              =>
          span(
            Classes.of(Class.Status, Class.StatusFailed),
            role := "alert",
            s"The width was not saved: ${summon[DomValue[Problem.Text]].write(error.problems.head.text)}"
          )
        case Loaded.Garbled =>
          span(Classes.of(Class.Status, Class.StatusFailed), role := "alert", "The width was not saved.")
        case Loaded.Unreachable(_) =>
          span(
            Classes.of(Class.Status, Class.StatusFailed),
            role := "alert",
            "The server does not answer: the width was not saved."
          )
      },
      save.state.changes.collect { case Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => () } -->
        (_ => read.run(Some(TextWidth.key)))
    )

  private def advance(): Unit =
    Option(document.getElementById("page-content")).foreach { content =>
      val marks = content.querySelectorAll("mark[id^='hl']")
      MatchNav.next(current.now(), MatchNav.Count.of(marks.length)).foreach { next =>
        current
          .now()
          .filter(_.position < marks.length)
          .foreach(previous => marks(previous.position).classList.remove(Class.IsCurrent.name))
        val mark = marks(next.position)
        mark.classList.add(Class.IsCurrent.name)
        reveal(mark)
        current.set(Some(next))
      }
    }

object ReadingPage:
  def shown(width: TextWidth): Unit = width match
    case TextWidth.Wide    => document.body.classList.add(Class.IsWide.name)
    case TextWidth.Reading => document.body.classList.remove(Class.IsWide.name)

  def advances(event: KeyboardEvent): Boolean =
    event.key == "n" && !event.defaultPrevented && !(event.metaKey || event.ctrlKey || event.altKey) &&
      !Desk.typing(event.target)

  def nextLink(event: MouseEvent): Boolean = event.target match
    case element: Element => Option(element.closest("[data-matches] a[href='#hl1']")).isDefined
    case _                => false

  def install(transport: Fetcher, reveal: Element => Unit): Unit =
    Option(document.getElementById("page-content")).foreach { content =>
      val holder = document.createElement("div")
      val _ = content.parentNode.insertBefore(holder, content)
      val _ = render(holder, ReadingPage(transport, reveal).element)
    }
