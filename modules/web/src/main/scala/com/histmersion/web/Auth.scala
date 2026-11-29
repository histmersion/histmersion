package com.histmersion
package web

import com.histmersion.api.instance.UiConfig
import com.raquo.laminar.api.L.*
import org.scalajs.dom

import scala.scalajs.js
import com.histmersion.lint.{tolerated, LintRule}

object Auth:
  private val required = Var(false)

  @tolerated(LintRule.BooleanParam, "pending ADR 0027 (a state is an enum, not a Boolean)")
  def canWrite(required: Boolean, key: Option[String]): Boolean = !required || key.exists(_.trim.nonEmpty)

  def header(key: Option[String]): Option[(String, String)] =
    key.map(_.trim).filter(_.nonEmpty).map(k => "Authorization" -> s"Bearer $k")

  def requiredSignal: Signal[Boolean] = required.signal
  def writable: Signal[Boolean] = required.signal.combineWith(UiState.apiKey.signal).map(canWrite)
  @tolerated(LintRule.UnnamedBoolean, "pending ADR 0027 (a Boolean argument is passed by name)")
  def writableNow: Boolean = canWrite(required.now(), UiState.apiKey.now())

  private[web] def currentHeader: Option[(String, String)] = header(UiState.apiKey.now())

  def ownServer(url: String, origin: String): Boolean = url.startsWith("/") || url.startsWith(s"$origin/")

  private[web] def mapRequest(url: String): js.Object =
    currentHeader.filter(_ => ownServer(url, dom.window.location.origin)) match
      case Some((k, v)) => js.Dynamic.literal(url = url, headers = js.Dynamic.literal(k -> v))
      case None         => js.Dynamic.literal(url = url)

  val refused: Var[Boolean] = Var(false)

  def useKey(key: String): Unit =
    refused.set(false)
    UiState.set(UiState.apiKey := Some(key.trim).filter(_.nonEmpty))()

  def forget(): Unit = UiState.set(UiState.apiKey := None)()

  private[web] def rejected(): Unit =
    refused.set(true)
    required.set(true)
    if started then
      forget()
      WindowManager.open(WindowKey.ApiKey)

  private var started = false

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def start(keyRequired: UiConfig.KeyRequired): Unit =
    started = true
    required.set(keyRequired.keyRequired)

  def keyGate(into: dom.Element): Unit =
    val held = UiState.apiKey.now().isDefined
    if held then UiState.keepKey(None)
    val entered = Var("")
    into.textContent = ""
    val _ = render(
      into,
      div(
        cls := "tool-pane key-pane key-gate",
        h1("Histmersion"),
        p(
          cls := "muted",
          "From your network this server answers only with its API key (",
          code("auth.api-key"),
          "). The key is kept in this browser and sent with every request — never in a link."
        ),
        if held then p(cls := "form-error", role := "alert", "The server refused the key — enter it again.")
        else emptyNode,
        form(
          cls := "form-row",
          onSubmit.preventDefault --> { _ =>
            if entered.now().trim.nonEmpty then
              UiState.keepKey(Some(entered.now().trim))
              dom.window.location.reload()
          },
          input(
            typ := "password",
            cls := "field",
            aria.label := "API key",
            placeholder := "API key",
            autoComplete := "off",
            controlled(value <-- entered.signal, onInput.mapToValue --> entered.writer)
          ),
          button(
            typ := "submit",
            cls := "btn btn--primary",
            disabled <-- entered.signal.map(_.trim.isEmpty),
            "use key"
          )
        )
      )
    )

  def keyPane: HtmlElement =
    val entered = Var("")
    div(
      cls := "tool-pane key-pane",
      child <-- requiredSignal.map { req =>
        if !req then p(cls := "muted", "This server trusts your network: it needs no key from you.")
        else
          p(
            cls := "muted",
            "From your network this server answers only with its API key (",
            code("auth.api-key"),
            "). The key is kept in this browser and sent with every request — never in a link."
          )
      },
      child.maybe <-- refused.signal.map(r =>
        Option.when(r)(p(cls := "form-error", role := "alert", "The server refused the key — enter it again."))
      ),
      child <-- UiState.apiKey.signal.map {
        case Some(_) =>
          div(
            cls := "form-row",
            span(cls := "key-held", "A key is set."),
            button(typ := "button", cls := "btn", "forget key", onClick --> (_ => forget()))
          )
        case None =>
          form(
            cls := "form-row",
            onSubmit.preventDefault --> { _ =>
              if entered.now().trim.nonEmpty then
                useKey(entered.now())
                entered.set("")
            },
            input(
              typ := "password",
              cls := "field",
              aria.label := "API key",
              placeholder := "API key",
              autoComplete := "off",
              controlled(value <-- entered.signal, onInput.mapToValue --> entered.writer)
            ),
            button(
              typ := "submit",
              cls := "btn btn--primary",
              disabled <-- entered.signal.map(_.trim.isEmpty),
              "use key"
            )
          )
      }
    )

  def keyNeeded(what: String): HtmlElement =
    button(
      typ := "button",
      cls := "btn key-needed",
      Icon(Icon.Key),
      s" enter the API key to $what",
      onClick --> (_ => WindowManager.open(WindowKey.ApiKey))
    )
