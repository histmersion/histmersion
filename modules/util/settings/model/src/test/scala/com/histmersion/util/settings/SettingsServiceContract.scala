package com.histmersion.util.settings

import com.histmersion.domain.kernel.grant.Granted
import com.histmersion.domain.kernel.principal.Principal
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
      credential = None
    )

  private val host = read(setting(Setting.Key("histmersion.server.host"), Setting.Section("server")))
  private val port = read(setting(Setting.Key("histmersion.server.port"), Setting.Section("server")))
  private val title = read(setting(Setting.Key("histmersion.ui.title"), Setting.Section("ui")))

  private val header = Page.Header(
    Page.File(Some(Page.File.Path("/home/a/histmersion.conf")), Page.File.Presence.Exists, Page.File.Version("ab")),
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

  test("a prefix keeps the settings under it, whole segments only"):
    assertEquals(
      reading(service(state).page(Some(Setting.Key("histmersion.server")))).map(_.sections.flatMap(_.readings)),
      Right(Vector(host, port))
    )
    assertEquals(
      reading(service(state).page(Some(Setting.Key("histmersion.serv")))),
      Right(Page(header, Vector.empty))
    )
