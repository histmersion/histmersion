package com.histmersion
package web.shell

import api.kernel.ApiKey
import api.kernel.problem.{Error, Problem}
import api.kernel.style.Class
import web.kernel.markup.Classes
import web.kernel.request.Fetcher

import com.raquo.laminar.api.L.*
import org.scalajs.dom.window

final class KeyGate(transport: Fetcher):
  private val entered: Var[String] = Var("")
  private val state: Var[KeyGate.State] = Var(KeyGate.State.Asking)

  def element: HtmlElement =
    sectionTag(
      Classes.of(Class.Panel),
      h2(Classes.of(Class.PanelTitle), "API key"),
      p(
        Classes.of(Class.Status),
        "Beyond its public pages this server answers only with its API key (the file ",
        code("owner.key"),
        " beside your settings file, or ",
        code("auth.api-key"),
        "). The key opens a session for this browser and is not kept."
      ),
      child.text <-- state.signal.map(KeyGate.notice),
      state.signal.changes.filter(_ == KeyGate.State.Opened) --> (_ => window.location.reload()),
      form(
        Classes.of(Class.FormRow),
        onSubmit.preventDefault.compose(_.flatMapSwitch(_ => sent())) --> state.writer,
        input(
          typ := "password",
          Classes.of(Class.Field),
          aria.label := "API key",
          placeholder := "API key",
          autoComplete := "off",
          controlled(value <-- entered.signal, onInput.mapToValue --> entered.writer)
        ),
        button(
          typ := "submit",
          Classes.of(Class.Btn, Class.BtnPrimary),
          disabled <-- entered.signal.map(text => ApiKey.entered(text).isEmpty),
          "Use key"
        )
      )
    )

  private def sent(): EventStream[KeyGate.State] =
    ApiKey.entered(entered.now()) match
      case None      => EventStream.empty
      case Some(key) =>
        EventStream.merge(
          EventStream.fromValue(KeyGate.State.Sending),
          transport.open(key).map(KeyGate.after)
        )

object KeyGate:
  enum State derives CanEqual:
    case Asking, Sending, Opened, Refused, Unreachable

  def after(answer: Fetcher.Answer): State = answer match
    case Fetcher.Answer.Answered(status, _) if status >= 200 && status < 300 => State.Opened
    case Fetcher.Answer.Answered(_, _)                                       => State.Refused
    case Fetcher.Answer.Unreachable                                          => State.Unreachable

  def notice(state: State): String = state match
    case State.Asking      => ""
    case State.Sending     => "Opening a session…"
    case State.Opened      => "The session is open; reloading…"
    case State.Refused     => "The server refused the key: enter it again."
    case State.Unreachable => "The server does not answer."

  def needed(error: Error): Boolean =
    error.problems.toVector.exists(problem =>
      problem.group == Problem.Group("access") &&
        (problem.`case` == Problem.Case("KeyRequired") || problem.`case` == Problem.Case("WrongKey"))
    )
