package com.histmersion.util.settings

import com.histmersion.api.settings.{
  Change,
  Field,
  Page as WirePage,
  SettingsOperations,
  Write as WireWrite,
  Written as WireWritten
}
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.principal.{Principal, User}
import com.histmersion.operations.grant.{Authorizer, Grant}
import java.time.Instant
import java.util.concurrent.atomic.AtomicReference
import munit.FunSuite

final class SettingsHandlersSuite extends FunSuite:
  private val owner = Principal.Person(Id.v7[User](Instant.EPOCH, Id.Random(high = 1L, low = 2L)))

  private val port = Setting(
    key = Setting.Key("histmersion.server.port"),
    section = Setting.Section("server"),
    kind = Setting.Kind.Number,
    doc = Some(Setting.Doc("The port.")),
    default = Some(Setting.Value("8000")),
    variable = Some(Setting.Variable("HISTMERSION_PORT")),
    change = Setting.Change.SetOnce(Setting.Restart.Listener),
    credential = None
  )

  private val password = Setting(
    key = Setting.Key("histmersion.db.password"),
    section = Setting.Section("db"),
    kind = Setting.Kind.Text,
    doc = None,
    default = None,
    variable = None,
    change = Setting.Change.Rebuilt,
    credential = Some(Setting.Credential.FromEnvironment)
  )

  private val state = SettingsService.State(
    Page.Header(
      Page.File(
        Some(Page.File.Path("/home/a/histmersion.conf")),
        Page.File.Presence.Exists,
        Page.File.Version("ab"),
        Vector(Page.File.Unknown.Undeclared(Setting.Key("histmersion.ui.titel")))
      ),
      Page.Setup.Due,
      Page.Restart.Manual
    ),
    Catalogue(Vector(port, password), Map(Setting.Section("server") -> Setting.Doc("Where the server listens."))),
    Vector(
      Setting.Reading(
        port,
        inFile = Some(Setting.Value("9000")),
        effective = Some(Setting.Value("9100")),
        source = Setting.Source.Environment,
        credential = None
      ),
      Setting.Reading(
        password,
        inFile = None,
        effective = None,
        source = Setting.Source.Default,
        credential = Some(Setting.Disclosure(Setting.Form.Plain, None))
      )
    )
  )

  private val readers = new Authorizer.Policy:
    def permits(principal: Principal): Set[Grant.Name] = principal match
      case Principal.Person(_) | Principal.Local => Set(Grant.SettingsRead.name)
      case Principal.Anonymous                   => Set.empty

  private val handlers =
    SettingsHandlers(SettingsControllers(SettingsService.InMemory(AtomicReference(state))), Authorizer(readers))

  test("a reader gets every field in master's shape, the restart as its sentence"):
    val page = handlers.answer(SettingsOperations.Read, None, owner).fold(problems => fail(problems.toString), identity)
    assertEquals(page.sections.map(_.id), Vector(Field.Section("server"), Field.Section("db")))
    assertEquals(page.sections.map(_.doc), Vector(Field.Doc("Where the server listens."), Field.Doc("")))
    assertEquals(
      page.sections.head.fields,
      Vector(
        Field(
          key = Field.Key("histmersion.server.port"),
          section = Field.Section("server"),
          kind = Field.Kind.Number,
          doc = Field.Doc("The port."),
          default = Some(Field.Value("8000")),
          value = Some(Field.Value("9000")),
          effective = Some(Field.Value("9100")),
          source = Field.Source.Environment,
          envVar = Some(Field.Variable("HISTMERSION_PORT")),
          restart = Some(Field.Restart("the listener is bound once")),
          credential = None,
          locked = None,
          resolved = None
        )
      )
    )

  test("the page's header names the file, its version, and whether setup is due and a restart is possible"):
    val page = handlers.answer(SettingsOperations.Read, None, owner).fold(problems => fail(problems.toString), identity)
    assertEquals(
      (page.file, page.exists, page.version, page.problems, page.restartable, page.setupDue),
      (
        Some(WirePage.Path("/home/a/histmersion.conf")),
        WirePage.Exists(true),
        WirePage.Version("ab"),
        Vector(WirePage.Problem("histmersion.ui.titel is no setting: it is ignored")),
        WirePage.Restartable(false),
        WirePage.SetupDue(true)
      )
    )

  test("a credential is shown by its rule and form only"):
    val page = handlers
      .answer(SettingsOperations.Read, Some(Field.Key("histmersion.db")), owner)
      .fold(problems => fail(problems.toString), identity)
    assertEquals(
      page.sections.flatMap(_.fields).map(field => (field.key, field.effective, field.credential)),
      Vector(
        (
          Field.Key("histmersion.db.password"),
          None,
          Some(Field.Credential(Field.Credential.Rule.FromEnvironment, Field.Credential.Form.Plain, None))
        )
      )
    )

  private def writers: Authorizer.Policy = new Authorizer.Policy:
    def permits(principal: Principal): Set[Grant.Name] = Set(Grant.SettingsRead.name, Grant.SettingsWrite.name)

  private def writing: SettingsHandlers =
    SettingsHandlers(SettingsControllers(SettingsService.InMemory(AtomicReference(state))), Authorizer(writers))

  private def change(changes: Vector[Change]): WireWrite =
    WireWrite(
      changes,
      version = None,
      literalConsent = WireWrite.LiteralConsent(false),
      reload = WireWrite.Reload(true)
    )

  test("a write answers in master's shape: the file, the keys changed, the restart sentence, the environment's note"):
    val written = writing
      .answer(SettingsOperations.Save, change(Vector(Change(Field.Key("histmersion.server.port"), None))), owner)
      .fold(problems => fail(problems.toString), identity)
    assertEquals(
      (written.file, written.changed, written.unchanged, written.backup, written.created, written.reload),
      (
        WireWritten.File("/home/a/histmersion.conf"),
        Vector(Field.Key("histmersion.server.port")),
        Vector.empty,
        None,
        WireWritten.Created(false),
        None
      )
    )
    assertEquals(
      written.restart,
      Vector(WireWritten.RestartNote(Field.Key("histmersion.server.port"), Field.Restart("the listener is bound once")))
    )
    assertEquals(written.warnings.size, 1)
    assertEquals(written.restartable, WirePage.Restartable(false))

  test("a write with no change, or by a principal without settings.write, is refused"):
    assertEquals(
      writing.answer(SettingsOperations.Save, change(Vector.empty), owner).left.map(_.toVector),
      Left(Vector(Write.Problem.NothingToChange))
    )
    assertEquals(
      handlers
        .answer(SettingsOperations.Save, change(Vector(Change(Field.Key("histmersion.server.port"), None))), owner)
        .left
        .map(_.toVector),
      Left(Vector(Grant.Problem.NotPermitted(owner, Grant.SettingsWrite.name)))
    )

  test("a principal without settings.read is refused"):
    val refused = handlers.answer(SettingsOperations.Read, None, Principal.Anonymous)
    assertEquals(
      refused.left.map(_.toVector),
      Left(Vector(Grant.Problem.NotPermitted(Principal.Anonymous, Grant.SettingsRead.name)))
    )
