package com.histmersion
package web.shell

import api.catalogue.events.Event
import api.settings.instance.UiConfig
import web.activity.Activity
import web.kernel.route.{Addressed, Router}

import munit.FunSuite
import org.scalajs.dom.{window, MouseEvent, MouseEventInit}

final class RouteSuite extends FunSuite:
  private val addressed = summon[Addressed[Route]]

  private val every: Vector[Route] =
    Vector(Route.Explore, Route.Setup) ++ Route.Tab.values.toVector.flatMap(_.sections)

  test("every page has a path that reads back as the page"):
    every.foreach(route => assertEquals(addressed.route(addressed.path(route)), Some(route), route.toString))

  test("a place without a section opens its first, the root opens Explore, an unknown path opens nothing"):
    assertEquals(addressed.route(Addressed.segments("/library")), Some(Route.Library(LibrarySection.Sources)))
    assertEquals(addressed.route(Addressed.segments("/")), Some(Route.Explore))
    assertEquals(addressed.route(Addressed.segments("/settings/nowhere")), None)
    assertEquals(Addressed.pathname(addressed.path(Route.Settings(SettingsSection.About))), "/settings/about")

  test("the research overview is /research, as on master, and the old address still opens it"):
    assertEquals(Addressed.pathname(addressed.path(Route.Research(ResearchSection.Overview))), "/research")
    assertEquals(
      addressed.route(Addressed.segments("/research/overview")),
      Some(Route.Research(ResearchSection.Overview))
    )

  test("with the agents off, Decisions and Models leave the side list; a due setup opens the setup once"):
    val off = Some(UiConfig.AgentsEnabled(literal = false))
    val on = Some(UiConfig.AgentsEnabled(literal = true))
    assert(!Shell.offered(Route.Research(ResearchSection.Decisions), off))
    assert(!Shell.offered(Route.Research(ResearchSection.Models), off))
    assert(Shell.offered(Route.Research(ResearchSection.Goals), off))
    assert(Shell.offered(Route.Research(ResearchSection.Decisions), on))
    assert(Shell.offered(Route.Research(ResearchSection.Decisions), None))
    assert(Shell.toSetup(UiConfig.SetupDue(literal = true), Route.Explore))
    assert(!Shell.toSetup(UiConfig.SetupDue(literal = true), Route.Setup))
    assert(!Shell.toSetup(UiConfig.SetupDue(literal = false), Route.Explore))

  test("every tab's entry is one of its sections, and every section's page sits under its tab"):
    Route.Tab.values.foreach { tab =>
      assertEquals(tab.entry.tab, Some(tab))
      tab.sections.foreach(section => assertEquals(section.tab, Some(tab)))
    }
    assertEquals(Route.Setup.tab, None)

  test("every activity tab and item address reads back, including nonnumeric catalogue ids"):
    val paths = Vector(
      Vector("place", "pleiades:658512"),
      Vector("event", "vesuvius-79"),
      Vector("job", "background-job")
    ) ++ Activity.Tab.values.toVector.map(tab => addressed.path(Route.Activity(tab)))
    paths.foreach { path =>
      val route = addressed.route(path).getOrElse(fail(path.toString))
      assertEquals(addressed.route(addressed.path(route)), Some(route))
    }
    assertEquals(addressed.route(Vector("research", "activity", "unknown")), None)
    assertEquals(addressed.route(Vector("job", "")), None)

  test("a plain click on a page link stays in the page; a modified or middle click is left to the browser"):
    def click(button: Int, ctrl: Boolean): MouseEvent =
      val init = new MouseEventInit {}
      init.button = button
      init.ctrlKey = ctrl
      new MouseEvent("click", init)
    assert(Route.plain(click(0, ctrl = false)))
    assert(!Route.plain(click(0, ctrl = true)))
    assert(!Route.plain(click(1, ctrl = false)))
    assertEquals(Route.address(Route.EventPage(Event.Id("vesuvius 79"))), "/event/vesuvius%2079")

  test("going to the page already shown adds no history entry"):
    val router = Router[Route]
    router.go(Route.Library(LibrarySection.Sources))
    val before = window.history.length
    router.go(Route.Library(LibrarySection.Sources))
    assertEquals(window.history.length, before)
    router.go(Route.Explore)
    assertEquals(window.history.length, before + 1)
