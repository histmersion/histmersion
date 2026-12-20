package com.histmersion
package web.settings

import api.basemap.Basemap
import api.catalogue.events.Event
import api.kernel.operation.Permission
import api.media.imports.MediaImport
import api.settings.{Field, Page}
import web.kernel.entitlement.Entitlements
import web.setup.Wizard

import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

final class SetupLawSuite extends FunSuite:
  private def holds(law: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(300), law)
    assert(result.passed, result.toString)

  private val task =
    Gen.oneOf(Download.Bundled, Download.Presets, Download.Periods, Download.Map(Basemap.LayerWire("vector")))

  test("selecting a download is idempotent and keeps first selection order"):
    holds(Prop.forAll(Gen.listOf(task), task) { (initial, added) =>
      val chosen =
        initial.foldLeft(Vector.empty[Download])((current, next) => Wizard.selected(current, next, on = true))
      val once = Wizard.selected(chosen, added, on = true)
      once == (initial :+ added).distinct.toVector && Wizard.selected(once, added, on = true) == once
    })

  test("deselecting removes exactly that download and is idempotent"):
    holds(Prop.forAll(Gen.listOf(task), task) { (initial, removed) =>
      val chosen = initial.distinct.toVector
      val once = Wizard.selected(chosen, removed, on = false)
      once == chosen.filterNot(_ == removed) && Wizard.selected(once, removed, on = false) == once
    })

  test("the wizard's steps stay bounded and next then back returns to each interior step"):
    assertEquals(Wizard.Step.Welcome.back, Wizard.Step.Welcome)
    assertEquals(Wizard.Step.Ready.next, Wizard.Step.Ready)
    Wizard.Step.values.toVector.filterNot(_ == Wizard.Step.Ready).foreach(step => assertEquals(step.next.back, step))

  test("finishing changes only the server-described completion field and is idempotent"):
    val completed = Field(
      Field.Key("histmersion.setup.completed"),
      Field.Section("setup"),
      Field.Kind.Flag,
      Field.Doc("Completed"),
      default = Some(Field.Value("false")),
      value = None,
      effective = Some(Field.Value("false")),
      Field.Source.Default,
      None,
      None,
      None,
      None,
      resolved = None
    )
    val page = Page(
      None,
      Page.Exists(literal = false),
      Page.Version("version"),
      Vector(Page.Section(completed.section, completed.doc, Vector(completed))),
      Vector.empty,
      Page.Restartable(literal = false),
      Page.SetupDue(literal = true)
    )
    val once = Wizard.completed(Draft.of(page))
    assertEquals(once.changes.map(_.key), Vector(completed.key))
    assertEquals(Wizard.completed(once).changes, once.changes)
    assertEquals(Wizard.completed(Draft(Vector.empty, Map.empty)).changes, Vector.empty)

  test("download writes require their own permission, independently of settings.write"):
    val settings = Entitlements.of(Vector(Permission.Name("settings.write")))
    assert(Download.Map(Basemap.LayerWire("vector")).permitted(settings))
    assert(!Download.Bundled.permitted(settings))
    assert(!Download.Periods.permitted(settings))
    assert(!Download.Bundled.permitted(Entitlements.none))

  test("master's recommendations select maps, boundaries and GVP/NOAA events"):
    assert(Wizard.recommended(Download.Map(Basemap.LayerWire("vector"))))
    assert(Wizard.recommended(Download.Bundled))
    assert(Wizard.recommended(Download.Events(Event.Provider("gvp"))))
    assert(Wizard.recommended(Download.Events(Event.Provider("noaa"))))
    assert(!Wizard.recommended(Download.Events(Event.Provider("other"))))
    assert(!Wizard.recommended(Download.Pictures(MediaImport.Provider("wikidata"))))
    assert(!Wizard.recommended(Download.Periods))
