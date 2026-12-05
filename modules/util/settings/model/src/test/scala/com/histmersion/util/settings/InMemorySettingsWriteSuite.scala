package com.histmersion.util.settings

import com.histmersion.domain.kernel.grant.Granted
import com.histmersion.domain.kernel.principal.Principal
import com.histmersion.util.nonempty.NonEmptyVector
import java.util.concurrent.atomic.AtomicReference
import munit.FunSuite

final class InMemorySettingsWriteSuite extends FunSuite:
  import InMemorySettingsWriteSuite.*

  test("a write changes the reading, creates the file, notes the restart, and a second one leaves it unchanged"):
    val settings = SettingsService.InMemory(AtomicReference(fresh))
    val first = writing(settings.write(set(Write.Typed("8001"), None))).getOrElse(fail("refused"))
    assertEquals(
      (first.changed, first.unchanged, first.created, first.restarts),
      (
        Vector(port.key),
        Vector.empty,
        Write.Created.Created,
        Vector(Write.Restarted(port.key, Setting.Restart.Listener))
      )
    )
    assertNotEquals(first.file.version, Page.File.Version.missing)
    val page = reading(settings.page(None)).getOrElse(fail("no page"))
    assertEquals(page.header.setup, Page.Setup.Done)
    assertEquals(page.sections.flatMap(_.readings).map(_.inFile), Vector(Some(Setting.Value("8001"))))
    val second = writing(settings.write(set(Write.Typed("8001"), Some(first.file.version)))).getOrElse(fail("refused"))
    assertEquals(
      (second.changed, second.unchanged, second.file.version),
      (Vector.empty, Vector(port.key), first.file.version)
    )

  test("a write that expects another version of the file is refused as a conflict"):
    val stale = Page.File.Version("0123")
    assertEquals(
      writing(SettingsService.InMemory(AtomicReference(fresh)).write(set(Write.Typed("8001"), Some(stale)))),
      Left(NonEmptyVector.one(Write.Problem.Changed(expected = stale, found = Page.File.Version.missing)))
    )

object InMemorySettingsWriteSuite:
  def port: Setting = Setting(
    key = Setting.Key("histmersion.server.port"),
    section = Setting.Section("server"),
    kind = Setting.Kind.Number,
    doc = None,
    default = Some(Setting.Value("8000")),
    variable = Some(Setting.Variable("HISTMERSION_PORT")),
    change = Setting.Change.SetOnce(Setting.Restart.Listener),
    credential = None
  )

  def fresh: SettingsService.State = SettingsService.State(
    Page.Header(Page.File.absent, Page.Setup.Due, Page.Restart.Manual),
    Catalogue(Vector(port), Map.empty),
    Vector(
      Setting.Reading(
        port,
        inFile = None,
        effective = port.default,
        source = Setting.Source.Default,
        credential = None,
        lock = None
      )
    )
  )

  def set(typed: Write.Typed, expected: Option[Page.File.Version]): Write =
    Write(NonEmptyVector.one(Write.Edit.Set(port.key, typed)), expected, Write.Consent.Withheld)

  def writing[A](work: Granted.SettingsWrite ?=> A): A = work(using Granted.SettingsWrite(Principal.Anonymous))

  def reading[A](work: Granted.SettingsRead ?=> A): A = work(using Granted.SettingsRead(Principal.Anonymous))
