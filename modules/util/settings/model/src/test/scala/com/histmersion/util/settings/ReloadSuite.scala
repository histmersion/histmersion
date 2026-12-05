package com.histmersion.util.settings

import com.histmersion.util.runtime.{Generation, Graph, Hot, Plan}
import munit.FunSuite

final class ReloadSuite extends FunSuite:
  private def setting(key: Setting.Key, change: Setting.Change): Setting =
    Setting(
      key = key,
      section = Setting.Section("server"),
      kind = Setting.Kind.Number,
      doc = None,
      default = None,
      variable = None,
      change = change,
      credential = None
    )

  private val catalogue = Catalogue(
    Vector(
      setting(Setting.Key("histmersion.server.port"), Setting.Change.SetOnce(Setting.Restart.Listener)),
      setting(Setting.Key("histmersion.personal.list-limit"), Setting.Change.Rebuilt)
    ),
    Map.empty
  )

  test("a changed key a restart applies is restart-only; the others, an open block's among them, apply in place"):
    val changed = Vector(
      Setting.Key("histmersion.personal.list-limit"),
      Setting.Key("histmersion.server.port"),
      Setting.Key("histmersion.plugins.demo.enabled")
    )
    assertEquals(
      Reload.Changes.of(catalogue, changed),
      Reload.Changes(
        applied =
          Vector(Setting.Key("histmersion.personal.list-limit"), Setting.Key("histmersion.plugins.demo.enabled")),
        restartOnly = Vector(Setting.Key("histmersion.server.port"))
      )
    )

  test("a published reload names the parts rebuilt and, once each, the parts an older generation still holds"):
    val reloaded = Graph.Reload(
      generation = Generation.Number(4L),
      rebuilt = Vector(Plan.Name("personal.list-limit"), Plan.Name("database.pool")),
      draining = Vector(
        Hot.Draining(Plan.Name("database.pool"), Generation.Number(2L)),
        Hot.Draining(Plan.Name("database.pool"), Generation.Number(3L))
      ),
      notes = Vector.empty
    )
    assertEquals(
      Reload.Result.of(reloaded),
      Reload.Result.Published(
        rebuilt = Vector(Reload.Part("personal.list-limit"), Reload.Part("database.pool")),
        draining = Vector(Reload.Part("database.pool")),
        notes = Vector.empty
      )
    )
    assertEquals(Reload.Generation.of(reloaded.generation), Reload.Generation(4L))

  test("nothing changed is nothing to apply and nothing to restart for"):
    assertEquals(Reload.Changes.of(catalogue, Vector.empty), Reload.Changes(Vector.empty, Vector.empty))
