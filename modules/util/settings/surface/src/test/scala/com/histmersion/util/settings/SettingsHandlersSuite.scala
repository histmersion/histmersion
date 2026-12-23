package com.histmersion
package util.settings

import api.kernel.operation.{Permission, Requires}
import api.kernel.problem.Problem as WireProblem
import api.settings.{Change, Field, Page as WirePage, SettingsOperations, Write as WireWrite, Written as WireWritten}
import domain.kernel.entity.Id
import domain.kernel.principal.{Principal, User}
import domain.kernel.problem.{Problem as KernelProblem, Problems}
import operations.grant.{Authorizer, Grant}
import operations.registry.Answers
import util.database.SharedState
import util.nonempty.NonEmptyVector

import munit.FunSuite

import java.time.Instant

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
        Vector(Page.File.Unknown.OutsideRoot(Setting.Key("ui.titel")))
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
        credential = None,
        lock = None
      ),
      Setting.Reading(
        password,
        inFile = None,
        effective = None,
        source = Setting.Source.Default,
        credential = Some(Setting.Disclosure(Setting.Form.Plain, None)),
        lock = None
      )
    )
  )

  private val readers = new Authorizer.Policy:
    def permits(principal: Principal): Set[Grant.Name] = principal match
      case Principal.Person(_) | Principal.Local | Principal.Delegated => Set(Grant.SettingsRead.name)
      case Principal.Anonymous | Principal.System(_)                   => Set.empty

  private def worded: Answers = new Answers:
    def wire(problem: KernelProblem): WireProblem = problem match
      case Write.Problem.NothingToChange =>
        WireProblem(
          WireProblem.Group("settings"),
          WireProblem.Case("NothingToChange"),
          WireProblem.Text("NothingToChange")
        )
      case _ => WireProblem(WireProblem.Group("server"), WireProblem.Case("Other"), WireProblem.Text("other"))

  private def source(state: SettingsService.State): SettingsSource = new SettingsSource:
    def catalogue: Catalogue = state.catalogue
    def file: Page.File = state.header.file
    def setup: Page.Setup = state.header.setup
    def readings: Either[Problems, Vector[Setting.Reading]] = Right(state.readings)
    def write(write: Write, notes: Vector[Write.Note], restart: Page.Restart): Either[Problems, Write.Written] =
      Left(NonEmptyVector.one(Write.Problem.NothingToChange))

  private def handlers: SettingsHandlers =
    SettingsHandlers(
      SettingsControllers(SettingsService.InMemory(SharedState(state)), worded),
      Authorizer(readers)
    )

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
        WirePage.Exists(literal = true),
        WirePage.Version("ab"),
        Vector(WirePage.Problem("ui.titel is no setting: it is ignored (settings go under histmersion { … })")),
        WirePage.Restartable(literal = false),
        WirePage.SetupDue(literal = true)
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
    SettingsHandlers(
      SettingsControllers(SettingsService.InMemory(SharedState(state)), worded),
      Authorizer(writers)
    )

  private def change(changes: Vector[Change]): WireWrite =
    WireWrite(
      changes,
      version = None,
      literalConsent = WireWrite.LiteralConsent(literal = false),
      reload = WireWrite.Reload(literal = true)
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
        WireWritten.Created(literal = false),
        Some(unchanged)
      )
    )
    assertEquals(
      written.restart,
      Vector(WireWritten.RestartNote(Field.Key("histmersion.server.port"), Field.Restart("the listener is bound once")))
    )
    assertEquals(written.warnings.size, 1)
    assertEquals(written.restartable, WirePage.Restartable(literal = false))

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

  test("a setting that runs programs, opens the network or holds a secret needs settings.admin as well"):
    val command = change(Vector(Change(Field.Key("histmersion.agents.providers.claude-code.extra-args"), None)))
    assertEquals(
      writing.answer(SettingsOperations.Save, command, owner).left.map(_.toVector),
      Left(Vector(Grant.Problem.NotPermitted(owner, Grant.SettingsAdmin.name)))
    )
    val administering = SettingsHandlers(
      SettingsControllers(SettingsService.InMemory(SharedState(state)), worded),
      Authorizer(new Authorizer.Policy:
        def permits(principal: Principal): Set[Grant.Name] =
          Set(Grant.SettingsRead.name, Grant.SettingsWrite.name, Grant.SettingsAdmin.name))
    )
    assertEquals(
      administering
        .answer(SettingsOperations.Save, change(Vector(Change(Field.Key("histmersion.server.port"), None))), owner)
        .map(_.changed),
      Right(Vector(Field.Key("histmersion.server.port")))
    )
    assert(
      administering
        .answer(SettingsOperations.Save, command, owner)
        .left
        .forall(!_.toVector.exists {
          case Grant.Problem.NotPermitted(_, _) => true
          case _                                => false
        })
    )

  private def unchanged: WireWritten.ReloadReport =
    WireWritten.ReloadReport(
      published = WireWritten.ReloadReport.Published(literal = false),
      generation = WireWritten.ReloadReport.Generation(0L),
      applied = Vector.empty,
      restartOnly = Vector.empty,
      rebuilt = Vector.empty,
      plugins = Vector.empty,
      draining = Vector.empty,
      errors = Vector.empty,
      warnings = Vector.empty,
      file = Some(WireWritten.File("/home/a/histmersion.conf"))
    )

  test("a write that asks for no reload answers no report"):
    val written = writing
      .answer(
        SettingsOperations.Save,
        WireWrite(
          Vector(Change(Field.Key("histmersion.server.port"), None)),
          version = None,
          literalConsent = WireWrite.LiteralConsent(literal = false),
          reload = WireWrite.Reload(literal = false)
        ),
        owner
      )
      .fold(problems => fail(problems.toString), identity)
    assertEquals(written.reload, None)

  test("a reload answers master's report; a reader may not reload"):
    assertEquals(writing.answer(SettingsOperations.Reload, (), owner), Right(unchanged))
    assertEquals(
      handlers.answer(SettingsOperations.Reload, (), owner).left.map(_.toVector),
      Left(Vector(Grant.Problem.NotPermitted(owner, Grant.SettingsWrite.name)))
    )

  test("a server under no service refuses a restart as unavailable"):
    assertEquals(
      writing.answer(SettingsOperations.RestartServer, (), owner).left.map(_.toVector),
      Left(Vector(Restarter.Problem.NoService))
    )

  test("a published reload lists what it rebuilt and words its notes; a refused one words its problems"):
    def reloaded(result: Reload.Result): WireWritten.ReloadReport =
      val reloader = new Reloader:
        def reload(): Reload.Report =
          Reload.Report(
            Reload.Generation(3L),
            Page.File.absent,
            Reload.Changes(
              applied = Vector(Setting.Key("histmersion.personal.list-limit")),
              restartOnly = Vector(Setting.Key("histmersion.server.port"))
            ),
            result
          )
      SettingsHandlers(
        SettingsControllers(SettingsService(source(state), reloader, Restarter.manual), worded),
        Authorizer(writers)
      )
        .answer(SettingsOperations.Reload, (), owner)
        .fold(problems => fail(problems.toString), identity)
    val published = reloaded(
      Reload.Result.Published(
        rebuilt = Vector(Reload.Part("personal.list-limit")),
        draining = Vector(Reload.Part("database.pool")),
        notes = Vector(Write.Problem.NothingToChange)
      )
    )
    assertEquals(
      (published.published, published.generation, published.applied, published.restartOnly, published.file),
      (
        WireWritten.ReloadReport.Published(literal = true),
        WireWritten.ReloadReport.Generation(3L),
        Vector(Field.Key("histmersion.personal.list-limit")),
        Vector(Field.Key("histmersion.server.port")),
        None
      )
    )
    assertEquals(
      (published.rebuilt, published.draining, published.warnings, published.errors),
      (
        Vector(WireWritten.ReloadReport.Part("personal.list-limit")),
        Vector(WireWritten.ReloadReport.Part("database.pool")),
        Vector(WireWritten.ReloadReport.Line("NothingToChange")),
        Vector.empty
      )
    )
    val refused = reloaded(Reload.Result.Refused(NonEmptyVector.one(Write.Problem.NothingToChange)))
    assertEquals(
      (refused.published, refused.rebuilt, refused.errors, refused.warnings),
      (
        WireWritten.ReloadReport.Published(literal = false),
        Vector.empty,
        Vector(WireWritten.ReloadReport.Line("NothingToChange")),
        Vector.empty
      )
    )

  test("every operation is refused for the permission its wire declaration requires"):
    def refusedFor[I, O](declared: SettingsOperations[I, O] & Requires[?], input: I): Unit =
      assertEquals(
        handlers.answer(declared, input, Principal.Anonymous).left.map(_.toVector),
        Left(Vector(Grant.Problem.NotPermitted(Principal.Anonymous, Grant.Name.lift.rewrapped(declared.permission))))
      )
    refusedFor(SettingsOperations.Read, None)
    refusedFor(SettingsOperations.Save, change(Vector(Change(Field.Key("histmersion.server.port"), None))))
    refusedFor(SettingsOperations.Reload, ())
    refusedFor(SettingsOperations.RestartServer, ())

  test("the wire's permissions are the grants' names"):
    assertEquals(Grant.all.map(grant => Permission.Name.lift.rewrapped(grant.name)), Permission.Named.all)

  test("a principal without settings.read is refused"):
    val refused = handlers.answer(SettingsOperations.Read, None, Principal.Anonymous)
    assertEquals(
      refused.left.map(_.toVector),
      Left(Vector(Grant.Problem.NotPermitted(Principal.Anonymous, Grant.SettingsRead.name)))
    )
