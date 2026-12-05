package com.histmersion.util.settings

import com.histmersion.domain.kernel.grant.Granted
import com.histmersion.domain.kernel.principal.Principal
import com.histmersion.util.nonempty.NonEmptyVector
import munit.FunSuite

abstract class SettingsServiceContract extends FunSuite:
  def service(state: SettingsService.State): SettingsService

  private def setting(key: Setting.Key, section: Setting.Section): Setting =
    Setting(
      key = key,
      section = section,
      kind = Setting.Kind.Text,
      doc = None,
      default = None,
      variable = None,
      change = Setting.Change.Rebuilt,
      credential = None
    )

  private def read(setting: Setting): Setting.Reading =
    Setting.Reading(
      setting,
      inFile = None,
      effective = Some(Setting.Value("x")),
      source = Setting.Source.Default,
      credential = None,
      lock = None
    )

  private val host = read(setting(Setting.Key("histmersion.server.host"), Setting.Section("server")))
  private val port = read(setting(Setting.Key("histmersion.server.port"), Setting.Section("server")))
  private val title = read(setting(Setting.Key("histmersion.ui.title"), Setting.Section("ui")))

  private val header = Page.Header(
    Page.File(
      Some(Page.File.Path("/home/a/histmersion.conf")),
      Page.File.Presence.Exists,
      Page.File.Version("ab"),
      Vector.empty
    ),
    Page.Setup.Done,
    Page.Restart.Manual
  )

  private val state = SettingsService.State(
    header,
    Catalogue(
      Vector(host.setting, port.setting, title.setting),
      Map(Setting.Section("server") -> Setting.Doc("Where the server listens."))
    ),
    Vector(host, port, title)
  )

  private def reading[A](work: Granted.SettingsRead ?=> A): A = work(using Granted.SettingsRead(Principal.Anonymous))

  test("the page lists every reading, by section in the catalogue's order, with the section's doc, under its header"):
    assertEquals(
      reading(service(state).page(None)),
      Right(
        Page(
          header,
          Vector(
            Page.Section(Setting.Section("server"), Some(Setting.Doc("Where the server listens.")), Vector(host, port)),
            Page.Section(Setting.Section("ui"), None, Vector(title))
          )
        )
      )
    )

  private def writing[A](work: Granted.SettingsWrite ?=> A): A =
    work(using Granted.SettingsWrite(Principal.Anonymous))

  private def token: Setting = Setting(
    key = Setting.Key("histmersion.db.password"),
    section = Setting.Section("db"),
    kind = Setting.Kind.Text,
    doc = None,
    default = None,
    variable = Some(Setting.Variable("HISTMERSION_DB_PASSWORD")),
    change = Setting.Change.Rebuilt,
    credential = Some(Setting.Credential.FromEnvironment)
  )

  private def pluginKey: Setting = Setting(
    key = Setting.Key("histmersion.plugins.demo.api-key"),
    section = Setting.Section("plugins"),
    kind = Setting.Kind.Text,
    doc = None,
    default = None,
    variable = None,
    change = Setting.Change.Rebuilt,
    credential = Some(Setting.Credential.Reference)
  )

  private def guarded: SettingsService.State = SettingsService.State(
    header,
    Catalogue(Vector(title.setting, token, pluginKey), Map.empty),
    Vector(title, read(token), read(pluginKey))
  )

  test("a write is refused, with every problem, for an unknown key and credentials the file may not hold"):
    val write = Write(
      NonEmptyVector.of(
        Write.Edit.Set(Setting.Key("histmersion.nowhere"), Write.Typed("1")),
        Write.Edit.Set(token.key, Write.Typed("secret")),
        Write.Edit.Set(pluginKey.key, Write.Typed("plain-text")),
        Write.Edit.Unset(title.setting.key)
      ),
      expected = None,
      consent = Write.Consent.Given
    )
    assertEquals(
      writing(service(guarded).write(write)),
      Left(
        NonEmptyVector.of(
          Write.Problem.Unknown(Setting.Key("histmersion.nowhere")),
          Write.Problem.OnlyFromEnvironment(token.key, token.variable),
          Write.Problem.NotAReference(pluginKey.key)
        )
      )
    )

  test("a key written into the file itself needs the literal consent"):
    val literal = NonEmptyVector.one(Write.Edit.Set(pluginKey.key, Write.Typed("value:abc")))
    assertEquals(
      writing(service(guarded).write(Write(literal, expected = None, consent = Write.Consent.Withheld))),
      Left(NonEmptyVector.one(Write.Problem.LiteralWithheld(pluginKey.key)))
    )

  test("a setting written with a substitution or in an included file is locked: a change to it is refused"):
    val substituted = Setting.Reading(
      host.setting,
      inFile = None,
      effective = Some(Setting.Value("x")),
      source = Setting.Source.File,
      credential = None,
      lock = Some(Setting.Lock.Substituted)
    )
    val included = Setting.Reading(
      port.setting,
      inFile = Some(Setting.Value("8100")),
      effective = Some(Setting.Value("8100")),
      source = Setting.Source.File,
      credential = None,
      lock = Some(Setting.Lock.Included(Setting.Lock.File("ports.conf")))
    )
    val locked = SettingsService.State(header, state.catalogue, Vector(substituted, included, title))
    val edits = NonEmptyVector.of(
      Write.Edit.Set(host.setting.key, Write.Typed("0.0.0.0")),
      Write.Edit.Unset(port.setting.key)
    )
    assertEquals(
      writing(service(locked).write(Write(edits, expected = None, consent = Write.Consent.Withheld))),
      Left(
        NonEmptyVector.of(
          Write.Problem.Substituted(host.setting.key),
          Write.Problem.Included(port.setting.key, Setting.Lock.File("ports.conf"))
        )
      )
    )
    assertEquals(
      reading(service(locked).page(None)).map(_.sections.flatMap(_.readings).flatMap(_.lock)),
      Right(Vector(Setting.Lock.Substituted, Setting.Lock.Included(Setting.Lock.File("ports.conf"))))
    )

  test("a server that runs under no service cannot restart itself, and its page says so"):
    assertEquals(writing(service(state).restart()), Left(NonEmptyVector.one(Restarter.Problem.NoService)))
    assertEquals(reading(service(state).page(None)).map(_.header.restart), Right(Page.Restart.Manual))

  test("a server under its service restarts when asked, and its page offers it"):
    val restartable = SettingsService.State(
      Page.Header(header.file, header.setup, Page.Restart.Restartable),
      state.catalogue,
      state.readings
    )
    assertEquals(writing(service(restartable).restart()), Right(Restarter.Asked.Restarting))
    assertEquals(reading(service(restartable).page(None)).map(_.header.restart), Right(Page.Restart.Restartable))

  test("a reload with nothing changed publishes nothing and names the file"):
    assertEquals(
      writing(service(state).reload()),
      Reload.Report(
        Reload.Generation(0L),
        header.file,
        Reload.Changes(Vector.empty, Vector.empty),
        Reload.Result.Unchanged
      )
    )

  test("a prefix keeps the settings under it, whole segments only"):
    assertEquals(
      reading(service(state).page(Some(Setting.Key("histmersion.server")))).map(_.sections.flatMap(_.readings)),
      Right(Vector(host, port))
    )
    assertEquals(
      reading(service(state).page(Some(Setting.Key("histmersion.serv")))),
      Right(Page(header, Vector.empty))
    )
