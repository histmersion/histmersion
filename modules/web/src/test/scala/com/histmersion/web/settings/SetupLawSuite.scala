package com.histmersion
package web.settings

import api.basemap.Basemap
import api.catalogue.events.Event
import api.catalogue.gazetteer.Gazetteer
import api.kernel.operation.Permission
import api.media.imports.MediaImport
import api.settings.{Field, Page}
import web.kernel.entitlement.Entitlements
import web.setup.Wizard

import hearth.kindlings.optics.syntax.*
import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

final class SetupLawSuite extends FunSuite:
  private def holds(law: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(300), law)
    assert(result.passed, result.toString)

  private val start = StartPlace.anatolia

  private val choice: Gen[Wizard.Choices] =
    for
      email <- Gen.oneOf(None, Some("me@example.org"), Some("  me@example.org "))
      area <- Gen.oneOf(None, Some("world"), Some("-12,20,90,62"))
      flags <- Gen.listOfN(6, Gen.oneOf(true, false))
      calibre <- Gen.oneOf(None, Some("~/Calibre Library"))
    yield Wizard.Choices(
      email = email,
      finders = Map("archive-org" -> flags(5)),
      area = area,
      boundaries = flags(0),
      events = flags(1),
      pictures = flags(2),
      morePlaces = flags(3),
      agents = flags(4),
      calibre = calibre
    )

  test("the wizard's steps stay bounded and next then back returns to each interior step"):
    assertEquals(Wizard.Step.Welcome.back, Wizard.Step.Welcome)
    assertEquals(Wizard.Step.Ready.next, Wizard.Step.Ready)
    Wizard.Step.values.toVector.filterNot(_ == Wizard.Step.Ready).foreach(step => assertEquals(step.next.back, step))
    assertEquals(Wizard.Step.values.toVector.filter(_.optional), Vector(Wizard.Step.Agents, Wizard.Step.Calibre))
    assertEquals(Wizard.Step.Welcome.title, "Welcome to Histmersion")

  test("nothing chosen differently writes only the completion mark"):
    holds(Prop.forAll(choice) { chosen =>
      Wizard.changes(chosen = chosen, before = chosen, start = start, startBefore = start).map(_.key) == Vector(
        Field.Key("histmersion.setup.completed")
      )
    })

  test("each changed choice writes its own setting once, and the completion mark last"):
    val before = Wizard.Choices.none.modify(_.finders).setTo(Map("archive-org" -> true))
    val chosen = before
      .modify(_.email)
      .setTo(Some(" me@example.org "))
      .modify(_.area)
      .setTo(Some("-12,20,90,62"))
      .modify(_.agents)
      .setTo(true)
      .modify(_.calibre)
      .setTo(Some("~/Calibre Library"))
      .modify(_.finders)
      .setTo(Map("archive-org" -> false))
    val elsewhere = start.choosing(StartPlace.Mode.Place)
    assertEquals(
      Wizard.changes(chosen = chosen, before = before, start = elsewhere, startBefore = start).map(_.key),
      Vector(
        Field.Key("histmersion.acquire.contact-email"),
        Field.Key("histmersion.basemap.bbox"),
        Field.Key("histmersion.agents.enabled"),
        Field.Key("histmersion.cli.calibre.library-dir"),
        Field.Key("histmersion.plugins.archive-org.enabled"),
        Field.Key("histmersion.ui.map-start.mode"),
        Field.Key("histmersion.ui.map-start.lat"),
        Field.Key("histmersion.ui.map-start.lon"),
        Field.Key("histmersion.ui.map-start.zoom"),
        Field.Key("histmersion.ui.map-start.label"),
        Field.Key("histmersion.setup.completed")
      )
    )

  test("the downloads follow the choices, the map first, GVP and NOAA for events"):
    assertEquals(
      Wizard.downloads(Wizard.Choices.none),
      Vector(
        Download.Area(Basemap.Status.Bbox("world")),
        Download.Bundled,
        Download.Events(Event.Provider("gvp")),
        Download.Events(Event.Provider("noaa"))
      )
    )
    val everything = Wizard.Choices.none.modify(_.pictures).setTo(true).modify(_.morePlaces).setTo(true)
    assert(Wizard.downloads(everything).contains(Download.Pictures(MediaImport.Provider("wikidata"))))
    assert(Wizard.downloads(everything).contains(Download.Places(Gazetteer.Source("geonames"))))
    val nothing = Wizard.Choices.none
      .modify(_.area)
      .setTo(None)
      .modify(_.boundaries)
      .setTo(false)
      .modify(_.events)
      .setTo(false)
    assertEquals(Wizard.downloads(nothing), Vector.empty)
    assertEquals(Wizard.summary(nothing, Vector.empty), Vector("Nothing to download."))

  test("the areas come from the server's list, a malformed entry skipped"):
    assertEquals(
      Wizard.area("The whole world|world|8.8"),
      Some(Wizard.Area(label = "The whole world", bbox = "world", gigabytes = 8.8))
    )
    assertEquals(Wizard.area("no size|world"), None)
    assertEquals(Wizard.area("bad|world|lots"), None)
    assertEquals(Wizard.size(8.8), "8.8 GB")
    val areas = Vector(Wizard.Area(label = "The whole world", bbox = "world", gigabytes = 8.8))
    assertEquals(Wizard.summary(Wizard.Choices.none, areas).head, "The background map (about 8.8 GB)")
    assertEquals(
      Wizard.areaNote(Some("world")),
      "Recommended. Sites and events from every continent appear on the map."
    )
    assertEquals(Wizard.areaNote(None), "Coastlines only. You can download later.")

  test("download writes require their own permission, independently of settings.write"):
    val settings = Entitlements.of(Vector(Permission.Name("settings.write")))
    assert(Download.Map(Basemap.LayerWire("vector")).permitted(settings))
    assert(Download.Area(Basemap.Status.Bbox("world")).permitted(settings))
    assert(!Download.Bundled.permitted(settings))
    assert(!Download.Periods.permitted(settings))
    assert(!Download.Bundled.permitted(Entitlements.none))

  test("the choices read from the page and the finders from the plugins"):
    val page = Page(
      None,
      Page.Exists(literal = false),
      Page.Version("version"),
      Vector.empty,
      Vector.empty,
      Page.Restartable(literal = false),
      Page.SetupDue(literal = true)
    )
    assertEquals(Wizard.Choices.of(page, Vector.empty), Wizard.Choices.none)
