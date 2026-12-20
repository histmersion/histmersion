package com.histmersion
package web.settings

import api.kernel.style.Class
import api.settings.Field
import kernel.boundary.dom.DomValue
import web.kernel.markup.Classes

import com.raquo.laminar.api.L.*

object SettingControl:
  enum Access derives CanEqual:
    case Read, Write

  def element(field: Field, draft: Var[Draft], busy: Signal[Boolean], access: Access): HtmlElement =
    val shown = draft.signal.map(_.shown(field))
    div(
      Classes.of(Class.SettingRow),
      Classes.when(draft.signal.map(_.edits.contains(field.key)), Class.IsChanged),
      label(
        Classes.of(Class.SettingName),
        span(written(field.key)),
        if access == Access.Write then control(field, shown, busy, text => draft.update(_.set(field.key, Some(text))))
        else span(Classes.of(Class.Status), child.text <-- shown.map(_.fold("")(written(_))))
      ),
      p(Classes.of(Class.SettingDoc), written(field.doc)),
      field.credential.map(credential => credentialState(credential)),
      field.envVar.map(variable => p(Classes.of(Class.Muted), s"Environment variable: ${written(variable)}")),
      field.locked.map(why => p(Classes.of(Class.Status), written(why))),
      Option.when(field.source == Field.Source.Environment)(
        p(Classes.of(Class.Status), "The environment overrides the settings file while it is set.")
      ),
      field.resolved.map(resolved => p(Classes.of(Class.Muted), s"Auto comes to ${written(resolved)} on the server.")),
      field.restart.map(why => p(Classes.of(Class.Muted), s"Takes effect after a restart: ${written(why)}.")),
      field.default.map(default => p(Classes.of(Class.Muted), s"Default: ${written(Draft.Text.rendered(default))}")),
      Option.when(access == Access.Write && Draft.editable(field))(
        div(
          Classes.of(Class.Toolbar),
          button(
            typ := "button",
            Classes.of(Class.Btn),
            "Use the default",
            disabled <-- busy,
            onClick --> (_ => draft.update(_.set(field.key, None)))
          )
        )
      )
    )

  private def control(
      field: Field,
      shown: Signal[Option[Draft.Text]],
      busy: Signal[Boolean],
      set: Draft.Text => Unit
  ): HtmlElement =
    if field.credential.exists(_.rule == Field.Credential.Rule.FromEnvironment) then
      span(Classes.of(Class.Status), "Set this key in the server's environment.")
    else
      field.kind match
        case Field.Kind.Flag =>
          input(
            typ := "checkbox",
            aria.label := written(field.key),
            Classes.of(Class.Field, Class.SettingCheck),
            disabled <-- busy.map(_ || !Draft.editable(field)),
            controlled(
              checked <-- shown.map(_.exists(_.on)),
              onClick.mapToChecked --> (on => set(Draft.Text.flag(on)))
            )
          )
        case Field.Kind.Text | Field.Kind.Number | Field.Kind.Items | Field.Kind.Any =>
          input(
            typ := "text",
            aria.label := written(field.key),
            Classes.of(Class.Field),
            disabled <-- busy.map(_ || !Draft.editable(field)),
            inputMode := (if field.kind == Field.Kind.Number then "decimal" else "text"),
            placeholder := (if field.credential.isDefined then "env:VARIABLE or vault:reference" else ""),
            controlled(
              value <-- shown.map(_.fold("")(written(_))),
              onInput.mapToValue --> (text => set(Draft.Text.entered(text)))
            )
          )

  private def credentialState(credential: Field.Credential): HtmlElement =
    val state = credential.form match
      case Field.Credential.Form.Unset       => "Not set"
      case Field.Credential.Form.Environment => "Set · from an environment variable"
      case Field.Credential.Form.Vault       => "Set · from a password manager"
      case Field.Credential.Form.Literal     => "Set · kept in the settings file"
      case Field.Credential.Form.Plain       => "Set · kept in the server's environment"
    p(Classes.of(Class.Status), state)

  private def written[T](text: T)(using dom: DomValue[T]): String = dom.write(text)
