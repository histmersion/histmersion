package com.histmersion
package server

import api.settings.instance.UiConfig
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import util.settings.Access

import munit.FunSuite

final class PageConfigSuite extends FunSuite:
  private val reference = "histmersion { server { port = 8000 } }"

  private def loopback: Access.Network = Access.Written("127.0.0.0/8").network.getOrElse(fail("no network"))

  test("the page's configuration names the map's language, the base map's source and whether agents run"):
    val composition = TestComposition(reference, Vector(loopback), TestComposition.owner).composition
    given Granted.InstanceRead = Granted.InstanceRead(Principal.Local)
    val page = composition.instanceControllers.config
    assertEquals(page.mapLanguage, UiConfig.MapLanguage("el"))
    assertEquals(page.baseMapSource, UiConfig.BaseMapSource("online"))
    assertEquals(page.agentsEnabled, UiConfig.AgentsEnabled(literal = false))
    assertEquals(composition.page.baseMapSource, UiConfig.BaseMapSource("auto"))
