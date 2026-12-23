package com.histmersion
package config.settings

import domain.kernel.principal.SystemRole
import util.settings.Roles

import munit.FunSuite

final class SystemRolesConfigSuite extends FunSuite:
  private def reference: String =
    String(getClass.getClassLoader.getResourceAsStream("reference.conf").readAllBytes(), "UTF-8")

  private def known: Set[Roles.Permission] =
    Set(
      Roles.Permission("instance.read"),
      Roles.Permission("library.read"),
      Roles.Permission("library.write"),
      Roles.Permission("research.read"),
      Roles.Permission("research.write"),
      Roles.Permission("catalogue.read"),
      Roles.Permission("data.backup"),
      Roles.Permission("lint.fix")
    )

  test("M3: the bundled housekeeping role holds its basics, the backup and the safe lint fixes, and nothing else"):
    val layers = Layers
      .of(reference, Layers.UserFile(path = None, text = None), Map.empty)
      .fold(problem => fail(problem.toString), identity)
    val roles = SystemRolesConfig.roles(layers.resolved, known).fold(problems => fail(problems.toString), identity)
    assertEquals(
      roles.of(SystemRole.Housekeeping),
      Roles.Holds.Listed(
        Set(Roles.Permission("instance.read"), Roles.Permission("data.backup"), Roles.Permission("lint.fix"))
      )
    )
