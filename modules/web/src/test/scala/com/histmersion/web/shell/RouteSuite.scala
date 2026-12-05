package com.histmersion.web.shell

import com.histmersion.web.kernel.route.Addressed
import munit.FunSuite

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
