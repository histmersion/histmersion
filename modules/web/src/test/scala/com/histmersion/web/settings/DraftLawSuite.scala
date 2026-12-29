package com.histmersion
package web.settings

import api.settings.{Change, Field, Page}
import kernel.boundary.dom.DomValue
import kernel.boundary.json.NewtypeJson.given
import web.shell.SettingsSection

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

final class DraftLawSuite extends FunSuite:
  private def holds(law: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(300), law)
    assert(result.passed, result.toString)

  private val text = Gen.listOf(Gen.oneOf('a', '"', '\\', '\n', '\t', 'ę', '中', '=', '#')).map(_.mkString)

  private def field(default: Option[Field.Value]): Field = Field(
    key = Field.Key("histmersion.ui.title"),
    section = Field.Section("ui"),
    kind = Field.Kind.Text,
    doc = Field.Doc("A title"),
    default = default,
    value = None,
    effective = default,
    source = Field.Source.Default,
    envVar = None,
    restart = None,
    credential = None,
    locked = None,
    resolved = None
  )

  test("entering the displayed form state is an identity, including escaped Unicode text"):
    holds(Prop.forAll(text) { plain =>
      val rendered = summon[DomValue[Field.Value]].read(writeToString(plain)).toOption
      val described = field(rendered)
      val initial = Draft(Vector(described), Map.empty)
      val shown = initial.shown(described)
      shown.map(summon[DomValue[Draft.Text]].write) == Some(plain) &&
      initial.set(described.key, shown).changes.isEmpty
    })

  test("a save sends exactly the changed keys and their last values"):
    val described = field(Some(Field.Value("\"before\"")))
    holds(Prop.forAll(text) { plain =>
      val initial = Draft(Vector(described), Map.empty)
      val changed = initial.set(described.key, Some(Draft.Text.entered(plain)))
      val expected = if plain == "before" then Vector.empty
      else Vector(Change(described.key, Some(Change.Value.lift.carried(Draft.Text.entered(plain)))))
      changed.changes.map(change => change.key -> change.value) == expected.map(change => change.key -> change.value) &&
      changed.write(Page.Version("version")).changes.map(change => change.key -> change.value) == expected.map(change =>
        change.key -> change.value
      )
    })

  test("editing back to the original and undo both remove the change"):
    val described = field(Some(Field.Value("\"before\"")))
    val initial = Draft(Vector(described), Map.empty)
    holds(Prop.forAll(text) { plain =>
      val changed = initial.set(described.key, Some(Draft.Text.entered(plain)))
      changed.undone.changes.isEmpty && changed.set(described.key, initial.shown(described)).changes.isEmpty
    })

  test("unknown and locked keys cannot enter the save, and resetting an absent override is a no-op"):
    val described = field(Some(Field.Value("\"before\"")))
    val locked = Field(
      described.key,
      described.section,
      described.kind,
      described.doc,
      default = described.default,
      value = described.value,
      effective = described.effective,
      described.source,
      described.envVar,
      described.restart,
      described.credential,
      Some(Field.Lock("included")),
      resolved = described.resolved
    )
    val draft = Draft(Vector(locked), Map.empty)
    assertEquals(draft.set(locked.key, Some(Draft.Text("after"))).changes, Vector.empty)
    assertEquals(draft.set(Field.Key("unknown"), Some(Draft.Text("after"))).changes, Vector.empty)
    assertEquals(Draft(Vector(described), Map.empty).set(described.key, None).changes, Vector.empty)

  test("every server field belongs to exactly one settings section, including new sections"):
    val described = field(Some(Field.Value("\"before\"")))
    val page = Page(
      None,
      Page.Exists(literal = false),
      Page.Version("version"),
      Vector(Page.Section(described.section, Field.Doc("UI"), Vector(described))),
      Vector.empty,
      Page.Restartable(literal = false),
      Page.SetupDue(literal = true)
    )
    val listed = SettingsSection.values.toVector.flatMap(Sections.in(page, _)).flatMap(_.fields).map(_.key)
    assertEquals(listed, Vector(described.key))

  test("the plugins section shows one card per plugin, its switch first, and every plugin field once"):
    def plugin(key: Field.Key, kind: Field.Kind): Field = Field(
      key = key,
      section = Field.Section("plugins"),
      kind = kind,
      doc = Field.Doc(""),
      default = None,
      value = None,
      effective = None,
      source = Field.Source.Default,
      envVar = None,
      restart = None,
      credential = None,
      locked = None,
      resolved = None
    )
    val fields = Vector(
      plugin(Field.Key("histmersion.plugins.calibre.library"), Field.Kind.Text),
      plugin(Field.Key("histmersion.plugins.calibre.enabled"), Field.Kind.Flag),
      plugin(Field.Key("histmersion.plugins.oabooks.enabled"), Field.Kind.Flag)
    )
    val page = Page(
      None,
      Page.Exists(literal = false),
      Page.Version("version"),
      Vector(Page.Section(Field.Section("plugins"), Field.Doc("Plugins"), fields)),
      Vector.empty,
      Page.Restartable(literal = false),
      Page.SetupDue(literal = true)
    )
    val cards = Sections.in(page, SettingsSection.Plugins)
    assertEquals(cards.map(_.id), Vector(Field.Section("calibre"), Field.Section("oabooks")))
    assertEquals(
      cards.head.fields.map(_.key),
      Vector(Field.Key("histmersion.plugins.calibre.enabled"), Field.Key("histmersion.plugins.calibre.library"))
    )
    assertEquals(
      SettingsSection.values.toVector.flatMap(Sections.in(page, _)).flatMap(_.fields).map(_.key).sortBy(_.toString),
      fields.map(_.key).sortBy(_.toString)
    )

  test("resetting a file override sends an unset, and returning to it removes the change"):
    val described = Field(
      Field.Key("histmersion.ui.title"),
      Field.Section("ui"),
      Field.Kind.Text,
      Field.Doc("Title"),
      default = Some(Field.Value("\"Default\"")),
      value = Some(Field.Value("\"Override\"")),
      effective = Some(Field.Value("\"Override\"")),
      Field.Source.File,
      None,
      None,
      None,
      None,
      resolved = None
    )
    val draft = Draft(Vector(described), Map.empty).set(described.key, None)
    assertEquals(draft.changes, Vector(Change(described.key, None)))
    assertEquals(draft.shown(described), Some(Draft.Text("Default")))
    assertEquals(draft.set(described.key, Some(Draft.Text("Override"))).changes, Vector.empty)

  test("environment-only keys cannot be written; references round trip without disclosing a secret"):
    val key = Field.Key("histmersion.plugins.example.api-key")
    def credential(rule: Field.Credential.Rule): Field = Field(
      key,
      Field.Section("plugins"),
      Field.Kind.Any,
      Field.Doc("A key reference"),
      default = None,
      value = None,
      effective = None,
      Field.Source.File,
      Some(Field.Variable("EXAMPLE_KEY")),
      None,
      Some(Field.Credential(rule, Field.Credential.Form.Environment, Some(Field.Text("env:EXAMPLE_KEY")))),
      None,
      resolved = None
    )
    val environment = credential(Field.Credential.Rule.FromEnvironment)
    val reference = credential(Field.Credential.Rule.Reference)
    assertEquals(Draft(Vector(environment), Map.empty).set(key, Some(Draft.Text("env:NEW_KEY"))).changes, Vector.empty)
    val draft = Draft(Vector(reference), Map.empty)
    assertEquals(draft.shown(reference), Some(Draft.Text("env:EXAMPLE_KEY")))
    assertEquals(draft.set(key, draft.shown(reference)).changes, Vector.empty)
    assertEquals(
      draft.set(key, Some(Draft.Text("env:NEW_KEY"))).changes,
      Vector(Change(key, Some(Change.Value("env:NEW_KEY"))))
    )

  test("changes keep the server's field order, independently of edit order"):
    val first = field(Some(Field.Value("\"first\"")))
    val second = Field(
      Field.Key("histmersion.ui.other"),
      first.section,
      first.kind,
      first.doc,
      default = Some(Field.Value("\"second\"")),
      value = None,
      effective = Some(Field.Value("\"second\"")),
      first.source,
      None,
      None,
      None,
      None,
      resolved = None
    )
    val draft = Draft(Vector(first, second), Map.empty)
      .set(second.key, Some(Draft.Text("changed second")))
      .set(first.key, Some(Draft.Text("changed first")))
    assertEquals(draft.changes.map(_.key), Vector(first.key, second.key))

  test("the Advanced catalogue search matches keys and documentation case-insensitively"):
    val described = field(Some(Field.Value("\"before\"")))
    assert(Draft.Text("").matches(described))
    assert(Draft.Text("UI.TITLE").matches(described))
    assert(Draft.Text("a TITLE").matches(described))
    assert(!Draft.Text("unrelated").matches(described))

  test("resetting an environment value without a file override sends no unchanged key"):
    val described = Field(
      key = Field.Key("histmersion.ui.enabled"),
      section = Field.Section("ui"),
      kind = Field.Kind.Flag,
      doc = Field.Doc("An environment override"),
      default = Some(Field.Value("false")),
      value = None,
      effective = Some(Field.Value("true")),
      source = Field.Source.Environment,
      envVar = Some(Field.Variable("EXAMPLE_ENABLED")),
      restart = None,
      credential = None,
      locked = None,
      resolved = None
    )
    val draft = Draft(Vector(described), Map.empty)
    assertEquals(draft.shown(described), Some(Draft.Text("true")))
    assertEquals(draft.set(described.key, None).changes, Vector.empty)
    assertEquals(draft.set(described.key, Some(Draft.Text("false"))).changes.map(_.key), Vector(described.key))
