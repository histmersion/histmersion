package com.histmersion
package web.shell

import web.activity.Activity
import web.kernel.route.{Addressed, Router}

import munit.FunSuite
import org.scalajs.dom.window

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

  test("going to the page already shown adds no history entry"):
    val router = Router[Route]
    router.go(Route.Library(LibrarySection.Sources))
    val before = window.history.length
    router.go(Route.Library(LibrarySection.Sources))
    assertEquals(window.history.length, before)
    router.go(Route.Explore)
    assertEquals(window.history.length, before + 1)
