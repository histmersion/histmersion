package com.histmersion
package web.settings

import api.kernel.operation.Permission
import api.kernel.style.Class
import api.settings.{Change, Field, Page, SettingsOperations, Write, Written}
import kernel.boundary.dom.DomValue
import web.explore.results.Sidebar
import web.kernel.entitlement.{Allowed, Entitlements}
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Loaded, Request}

import com.raquo.laminar.api.L.*

enum KeyReference(val scheme: String, val label: String, val hint: String) derives CanEqual:
  case Environment extends KeyReference("env", "Environment variable", "its name, e.g. HISTMERSION_CORE_KEY")
  case Keepassxc extends KeyReference("keepassxc", "KeePassXC entry", "Group/Entry#attribute")
  case OnePassword extends KeyReference("1password", "1Password item", "op://Vault/Item/field")
  case Bitwarden extends KeyReference("bitwarden", "Bitwarden item", "the item's name or id[#field]")
  case Literal extends KeyReference("value", "The value itself, in the settings file", "the key or password")

object KeyReference:
  def of(scheme: String): KeyReference = values.find(_.scheme == scheme).getOrElse(Environment)

  def reference(form: KeyReference, entry: String): Either[String, Draft.Text] =
    val trimmed = entry.trim
    if trimmed.isEmpty then Left(s"Write ${form.hint}.")
    else if form == Environment && !trimmed.matches("[A-Za-z_][A-Za-z0-9_]*") then
      Left(s"$trimmed is not an environment variable's name.")
    else Right(Draft.Text.entered(s"${form.scheme}:$trimmed"))

  def name(key: Field.Key): String =
    val relative = SettingControl.relative(key)
    relative.split('.').toList match
      case "plugins" :: id :: rest if rest.nonEmpty =>
        val what = SettingControl.lowered(SettingControl.humanize(rest.mkString(" "))).replace("api key", "API key")
        s"${SettingControl.pluginName(id)}: $what"
      case _ => named.getOrElse(relative, SettingControl.humanize(relative.replace('.', ' ')))

  private def named: Map[String, String] = Map(
    "auth.api-key" -> "This server's own key for changes",
    "db.password" -> "The database's password",
    "query.password" -> "The read-only query login's password",
    "acquire.core.api-key" -> "CORE (the key itself)",
    "acquire.semantic-scholar.api-key" -> "Semantic Scholar",
    "agents.providers.anthropic.api-key" -> "Anthropic",
    "agents.providers.openai.api-key" -> "OpenAI",
    "agents.providers.local.api-key" -> "A local AI server"
  )

  def standing(field: Field): String =
    field.credential.fold("") { credential =>
      val shown = credential.shown
        .filter(_ => credential.form != Field.Credential.Form.Literal)
        .fold("")(text => s" (${written(text)})")
      SettingControl.credentialState(credential) + shown
    }

  def isSet(field: Field): Boolean = field.credential.exists(_.form != Field.Credential.Form.Unset)

  def environmentRow(field: Field): HtmlElement =
    div(
      Classes.of(Class.SettingRow),
      dataAttr("key") := SettingControl.relative(field.key),
      div(
        Classes.of(Class.SettingHead),
        span(Classes.of(Class.SettingName), name(field.key)),
        span(Classes.of(Class.SettingKey, Class.Muted), SettingControl.relative(field.key))
      ),
      p(Classes.of(Class.KeyState), field.credential.fold("")(SettingControl.credentialState)),
      field.envVar.map(variable => p(Classes.of(Class.Muted), s"Environment variable: ${written(variable)}"))
    )

  def row(
      field: Field,
      held: Entitlements,
      transport: Fetcher,
      page: Signal[Option[Page]],
      read: Request[Option[Field.Key], Page]
  ): HtmlElement =
    div(
      Classes.of(Class.SettingRow),
      dataAttr("key") := SettingControl.relative(field.key),
      div(
        Classes.of(Class.SettingHead),
        span(Classes.of(Class.SettingName), name(field.key)),
        span(Classes.of(Class.SettingKey, Class.Muted), SettingControl.relative(field.key))
      ),
      p(Classes.of(Class.KeyState), standing(field)),
      held.allowed[Permission.SettingsWrite].fold[HtmlElement](span()) { writable =>
        given Allowed[Permission.SettingsWrite] = writable
        editor(field, transport, page, read)
      }
    )

  private def editor(
      field: Field,
      transport: Fetcher,
      page: Signal[Option[Page]],
      read: Request[Option[Field.Key], Page]
  )(using Allowed[Permission.SettingsWrite]): HtmlElement =
    val form = Var(Environment)
    val entry = Var("")
    val consent = Var(false)
    val problem = Var(Option.empty[String])
    val save = Request.of(SettingsOperations, SettingsOperations.Save, transport)
    val version = Var(Option.empty[Page.Version])
    def write(change: Option[Draft.Text]): Unit =
      save.run(
        Write(
          changes = Vector(Change(field.key, change.map(Change.Value.lift.carried(_)))),
          version = version.now(),
          literalConsent =
            if consent.now() then Write.LiteralConsent(literal = true) else Write.LiteralConsent(literal = false),
          reload = Write.Reload(literal = true)
        )
      )
    div(
      page --> (found => version.set(found.map(_.version))),
      save.state --> {
        case Loaded.Ready(_) =>
          entry.set("")
          read.run(None)
        case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
      },
      div(
        Classes.of(Class.KeyEdit, Class.Toolbar),
        select(
          Classes.of(Class.Field, Class.KeyForm),
          aria.label := "Where the key is kept",
          values.toVector.map(choice => option(value := choice.scheme, choice.label)),
          controlled(value <-- form.signal.map(_.scheme), onChange.mapToValue --> (chosen => form.set(of(chosen))))
        ),
        input(
          Classes.of(Class.Field, Class.KeyEntry),
          aria.label := "The reference",
          typ <-- form.signal.map(chosen => if chosen == Literal then "password" else "text"),
          placeholder <-- form.signal.map(_.hint),
          controlled(value <-- entry.signal, onInput.mapToValue --> entry.writer)
        ),
        button(
          typ := "button",
          Classes.of(Class.Btn, Class.BtnPrimary),
          "Save",
          disabled <-- save.state.map(Sidebar.busy),
          onClick --> (_ =>
            reference(form.now(), entry.now()) match
              case Left(why)   => problem.set(Some(why))
              case Right(text) =>
                problem.set(None)
                write(Some(text))
          )
        ),
        Option.when(isSet(field))(
          button(
            typ := "button",
            Classes.of(Class.Btn, Class.BtnGhost),
            "Remove",
            disabled <-- save.state.map(Sidebar.busy),
            onClick --> (_ => write(None))
          )
        )
      ),
      child <-- form.signal.map(chosen =>
        if chosen != Literal then emptyNode
        else
          label(
            Classes.of(Class.KeyConsent),
            input(typ := "checkbox", controlled(checked <-- consent.signal, onClick.mapToChecked --> consent.writer)),
            " I understand: anyone who can read the settings file can read this key."
          )
      ),
      child <-- problem.signal.map(
        _.fold[HtmlElement](span())(why => p(Classes.of(Class.Status, Class.StatusFailed), why))
      ),
      p(
        Classes.bound(save.state.map(Sidebar.statusClasses)),
        child.text <-- save.state.map(Sidebar.line[Written](Settings.savedLine))
      )
    )

  private def written[T](value: T)(using dom: DomValue[T]): String = dom.write(value)
