package com.histmersion
package web.settings

import api.kernel.style.Class
import api.settings.Field
import kernel.boundary.dom.DomValue
import web.kernel.markup.Classes

import com.raquo.laminar.api.L.*

import java.util.Locale

object SettingControl:
  enum Access derives CanEqual:
    case Read, Write

  def element(field: Field, draft: Var[Draft], busy: Signal[Boolean], access: Access): HtmlElement =
    element(field, draft, busy, access, nameOf(field.key), None)

  def element(
      field: Field,
      draft: Var[Draft],
      busy: Signal[Boolean],
      access: Access,
      name: String,
      help: Option[String]
  ): HtmlElement =
    val shown = draft.signal.map(_.shown(field))
    val set: Draft.Text => Unit = text => draft.update(_.set(field.key, Some(text)))
    val head =
      if field.kind == Field.Kind.Flag && access == Access.Write then
        label(Classes.of(Class.SettingName), control(field, name, shown, busy, set), " ", name)
      else label(Classes.of(Class.SettingName), name)
    div(
      Classes.of(Class.SettingRow),
      dataAttr("key") := relative(field.key),
      Classes.when(draft.signal.map(_.edits.contains(field.key)), Class.IsChanged),
      div(Classes.of(Class.SettingHead), head, span(Classes.of(Class.SettingKey, Class.Muted), relative(field.key))),
      help
        .orElse(Option(written(field.doc)).filter(_.nonEmpty))
        .map(text => p(Classes.of(Class.SettingDoc), text)),
      field.credential.map(credential => p(Classes.of(Class.KeyState), credentialState(credential))),
      if field.kind == Field.Kind.Flag && access == Access.Write then emptyNode
      else if access == Access.Write then control(field, name, shown, busy, set)
      else p(Classes.of(Class.Status), child.text <-- shown.map(_.fold("")(written(_)))),
      status(field, draft, busy, access)
    )

  def relative(key: Field.Key): String = written(key).stripPrefix("histmersion.")

  def nameOf(key: Field.Key): String =
    val leaf = relative(key).split('.').lastOption.getOrElse(relative(key))
    humanize(leaf)

  def humanize(id: String): String =
    val words = id.replace('-', ' ').replace('_', ' ').trim
    if words.isEmpty then words else s"${words.head.toUpper}${words.tail}"

  def defaultText(field: Field, default: Option[Draft.Text]): String =
    if field.kind == Field.Kind.Flag then s"${if default.exists(_.on) then "On" else "Off"} by default."
    else default.map(written(_)).filter(_.nonEmpty).fold("Default: (empty).")(text => s"Default: $text.")

  def standing(field: Field, edit: Option[Option[Draft.Text]]): String =
    val default = field.default.map(Draft.Text.rendered)
    edit match
      case Some(None)                                => "Back to the default when saved."
      case Some(Some(_))                             => "Changed — not saved yet."
      case None if field.source == Field.Source.File => s"Set in the settings file. ${defaultText(field, default)}"
      case None if field.kind == Field.Kind.Flag     => defaultText(field, default)
      case None                                      =>
        default.map(written(_)).filter(_.nonEmpty).fold("The default.")(text => s"The default: $text.")

  private def status(field: Field, draft: Var[Draft], busy: Signal[Boolean], access: Access): HtmlElement =
    div(
      Classes.of(Class.SettingStatus, Class.Muted),
      field.locked.map(why => span(Classes.of(Class.SettingWarning), written(why))),
      Option.when(field.source == Field.Source.Environment)(
        span(
          Classes.of(Class.SettingWarning),
          s"Set by the environment variable ${field.envVar.fold("")(written(_))}, which wins over the settings file while it is set."
        )
      ),
      Option.when(field.locked.isEmpty && field.source != Field.Source.Environment && field.credential.isEmpty)(
        span(child.text <-- draft.signal.map(current => standing(field, current.edits.get(field.key))))
      ),
      field.resolved.map(resolved => span(s"Auto comes to ${written(resolved)} on the server's machine.")),
      field.restart.map(why => span(s"Takes effect after a restart (${written(why)}).")),
      Option.when(access == Access.Write && field.source == Field.Source.File && Draft.editable(field))(
        button(
          typ := "button",
          Classes.of(Class.Btn, Class.BtnBare, Class.BtnSm),
          "Use the default",
          disabled <-- busy,
          onClick --> (_ => draft.update(_.set(field.key, None)))
        )
      )
    )

  private def control(
      field: Field,
      name: String,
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
            aria.label := name,
            Classes.of(Class.SettingCheck),
            disabled <-- busy.map(_ || !Draft.editable(field)),
            controlled(
              checked <-- shown.map(_.exists(_.on)),
              onClick.mapToChecked --> (on => set(Draft.Text.flag(on)))
            )
          )
        case Field.Kind.Text | Field.Kind.Number | Field.Kind.Items | Field.Kind.Any =>
          input(
            typ := "text",
            aria.label := name,
            Classes.of(
              (Vector(Class.Field, Class.SettingInput) ++
                Option.when(field.kind == Field.Kind.Number)(Class.SettingNumber))*
            ),
            disabled <-- busy.map(_ || !Draft.editable(field)),
            inputMode := (if field.kind == Field.Kind.Number then "decimal" else "text"),
            placeholder := (if field.kind == Field.Kind.Items then "[a, b, c]"
                            else if field.credential.isDefined then "env:VARIABLE or vault:reference"
                            else ""),
            controlled(
              value <-- shown.map(_.fold("")(written(_))),
              onInput.mapToValue --> (text => set(Draft.Text.entered(text)))
            )
          )

  def credentialState(credential: Field.Credential): String = credential.form match
    case Field.Credential.Form.Unset       => "Not set"
    case Field.Credential.Form.Environment => "Set · from an environment variable"
    case Field.Credential.Form.Vault       =>
      val manager = credential.shown
        .flatMap(text => written(text).split(':').headOption)
        .fold("a password manager")(id => pluginName(id))
      s"Set · from $manager"
    case Field.Credential.Form.Literal => "Set · the value is written in the settings file"
    case Field.Credential.Form.Plain   => "Set · kept in the server's environment"

  def pluginName(id: String): String =
    val named = Map(
      "archive-org" -> "Internet Archive",
      "oa-unpaywall" -> "Open access: Unpaywall",
      "oa-core" -> "Open access: CORE",
      "oa-openalex" -> "Open access: OpenAlex",
      "oa-landing" -> "Open access: publishers' own pages",
      "pmc" -> "PubMed Central",
      "arxiv" -> "arXiv",
      "keepassxc" -> "KeePassXC",
      "1password" -> "1Password",
      "bitwarden" -> "Bitwarden"
    )
    val families = Vector("ai-" -> "AI provider", "oa-" -> "Open access", "media-" -> "Pictures", "events-" -> "Events")
    named
      .get(id)
      .orElse(families.collectFirst {
        case (prefix, family) if id.startsWith(prefix) => s"$family: ${humanize(id.stripPrefix(prefix))}"
      })
      .getOrElse(humanize(id))

  def lowered(text: String): String = text.toLowerCase(Locale.ROOT)

  private def written[T](text: T)(using dom: DomValue[T]): String = dom.write(text)
