package com.histmersion
package web.settings

import api.settings.{Change, Field, Page, Write}
import kernel.Newtype
import kernel.boundary.dom.DomValue
import kernel.boundary.json.NewtypeJson.given

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, JsonReaderException}
import io.github.iltotore.iron.constraint.any.Pure

import java.util.Locale

final case class Draft(fields: Vector[Field], edits: Map[Field.Key, Option[Draft.Text]]):
  def shown(field: Field): Option[Draft.Text] = edits.get(field.key) match
    case Some(Some(text)) => Some(text)
    case Some(None)       => field.default.map(Draft.Text.rendered)
    case None             => Draft.before(field)

  def set(key: Field.Key, text: Option[Draft.Text]): Draft =
    fields.find(_.key == key).filter(Draft.editable).fold(this) { field =>
      val unchanged = text match
        case Some(next) => Draft.before(field).contains(next)
        case None       =>
          field.value.isEmpty && field.source != Field.Source.File &&
          field.credential.forall(_.form == Field.Credential.Form.Unset)
      Draft(fields, if unchanged then edits - key else edits.updated(key, text))
    }

  def changes: Vector[Change] =
    fields.flatMap(field => edits.get(field.key).map(text => Change(field.key, text.map(Change.Value.lift.carried(_)))))

  def write(version: Page.Version): Write = Write(
    changes = changes,
    version = Some(version),
    literalConsent = Write.LiteralConsent(literal = false),
    reload = Write.Reload(literal = true)
  )

  def undone: Draft = Draft(fields, Map.empty)

  def refreshed(found: Vector[Field]): Draft =
    Draft(found, edits.filter((key, _) => found.exists(_.key == key)))

object Draft:
  def of(page: Page): Draft = Draft(page.sections.flatMap(_.fields), Map.empty)

  def before(field: Field): Option[Text] = field.credential match
    case Some(credential) =>
      credential.form match
        case Field.Credential.Form.Environment | Field.Credential.Form.Vault =>
          credential.shown.map(Text.lift.carried(_))
        case Field.Credential.Form.Unset | Field.Credential.Form.Literal | Field.Credential.Form.Plain => None
    case None => field.value.orElse(field.effective).orElse(field.default).map(Text.rendered)

  def editable(field: Field): Boolean = field.locked.isEmpty &&
    !field.credential.exists(_.rule == Field.Credential.Rule.FromEnvironment)

  type Text = Text.T
  object Text extends Newtype[String, Pure]:
    def rendered(rendered: Field.Value): Text =
      val text = summon[DomValue[Field.Value]].write(rendered)
      val plain =
        if text.startsWith("\"") then
          try readFromString[String](text)
          catch case _: JsonReaderException => text
        else text
      carry(plain)

    def entered(text: String): Text = carry(text)

    def flag(on: Boolean): Text = carry(on.toString)

    extension (text: Text) def on: Boolean = unwrap(text) == "true"

    extension (text: Text)
      def matches(field: Field): Boolean =
        val query = unwrap(text).trim.toLowerCase(Locale.ROOT)
        summon[DomValue[Field.Key]].write(field.key).toLowerCase(Locale.ROOT).contains(query) ||
        summon[DomValue[Field.Doc]].write(field.doc).toLowerCase(Locale.ROOT).contains(query)
