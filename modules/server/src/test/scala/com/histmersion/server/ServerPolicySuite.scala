package com.histmersion
package server

import api.data.backup.BackupOperations
import api.data.checks.LintOperations
import api.kernel.operation.Permission
import config.settings.{Layers, ReferenceConf, RolesConfig, SystemRolesConfig}
import domain.kernel.grant.Granted
import domain.kernel.principal.{Principal, SystemRole}
import kernel.boundary.text.Show.shown
import operations.grant.{Authorizer, Grant}
import util.settings.{Roles, SystemRoles}

import munit.FunSuite
import org.ekrich.config.ConfigFactory

final class ServerPolicySuite extends FunSuite:
  private def authorizer: Authorizer =
    val stream = getClass.getClassLoader.getResourceAsStream("reference.conf")
    val reference =
      try String(stream.readAllBytes(), "UTF-8")
      finally stream.close()
    val layers = Layers
      .of(reference, Layers.UserFile.none, Map.empty)
      .fold(problems => fail(problems.toString), identity)
    val roles = RolesConfig
      .roles(layers, ReferenceConf.of(reference).catalogue, ServerPolicy.known)
      .fold(problems => fail(problems.toString), identity)
    val system = SystemRolesConfig
      .roles(layers.resolved, ServerPolicy.known)
      .fold(problems => fail(problems.toString), identity)
    Authorizer(ServerPolicy(roles, system))

  private def read(using grant: Granted.ResearchRead): Principal = grant.principal

  private def write(using grant: Granted.ResearchWrite): Principal = grant.principal

  test("the bundled anonymous role lends only the public instance reads: no research read, no write"):
    val policy = authorizer
    assertEquals(policy.permitted(Principal.Anonymous), Vector(Grant.InstanceRead))
    assertEquals(
      policy.lend(Grant.ResearchRead, Principal.Anonymous)(read).left.map(_.toVector),
      Left(Vector(Grant.Problem.NotPermitted(Principal.Anonymous, Grant.ResearchRead.name)))
    )
    assertEquals(
      policy.lend(Grant.ResearchWrite, Principal.Anonymous)(write).left.map(_.toVector),
      Left(Vector(Grant.Problem.NotPermitted(Principal.Anonymous, Grant.ResearchWrite.name)))
    )

  test("the public operations, all a request without the key may call, are the instance's own facts and the map"):
    val composition = TestComposition(
      "histmersion {\n  server {\n    port = 8000\n  }\n}\n",
      trusted = Vector.empty,
      trustedAs = TestComposition.owner
    ).composition
    val public = authorizer.permissions(Principal.Anonymous)
    assertEquals(
      composition.requirements.callable(public).map(_.shown).sorted,
      Vector("basemap", "basemap_tile", "commands", "config", "data_credits", "health", "session", "version")
    )

  test("the assistant's key holds every permission of the owner's but settings.admin"):
    val policy = authorizer
    assertEquals(
      policy.permitted(Principal.Delegated),
      policy.permitted(Principal.Local).filterNot(Vector[Grant[?]](Grant.SettingsAdmin).contains)
    )
    assert(policy.permitted(Principal.Local).contains(Grant.SettingsAdmin))

  test("each system role is lent exactly its configured permissions and never the trusted role's"):
    val policy = authorizer
    def lent(role: SystemRole): Vector[Grant[?]] = policy.permitted(Principal.System(role))
    assertEquals(lent(SystemRole.Managers), Vector(Grant.ResearchWrite, Grant.LibraryRead))
    assertEquals(
      lent(SystemRole.LibraryHousework),
      Vector(Grant.ResearchWrite, Grant.LibraryRead, Grant.LibraryWrite, Grant.CatalogueRead)
    )
    assertEquals(
      lent(SystemRole.ResearchKinds),
      Vector(Grant.ResearchRead, Grant.ResearchWrite, Grant.LibraryRead, Grant.LibraryWrite)
    )
    assertEquals(lent(SystemRole.Autopilot), Vector(Grant.ResearchWrite))
    assertEquals(lent(SystemRole.Housekeeping), Vector(Grant.InstanceRead, Grant.DataBackup, Grant.LintFix))
    assert(!lent(SystemRole.Housekeeping).contains(Grant.LibraryWrite))
    assert(!lent(SystemRole.Housekeeping).contains(Grant.ResearchWrite))
    assert(!lent(SystemRole.Housekeeping).contains(Grant.SettingsWrite))
    assert(!lent(SystemRole.Housekeeping).contains(Grant.CatalogueWrite))
    assert(policy.permitted(Principal.Local).contains(Grant.DataBackup))
    assert(policy.permitted(Principal.Local).contains(Grant.LintFix))
    val autopilot = Principal.System(SystemRole.Autopilot)
    assertEquals(policy.lend(Grant.ResearchWrite, autopilot)(write), Right(autopilot))
    assertEquals(
      policy.lend(Grant.ResearchRead, autopilot)(read).left.map(_.toVector),
      Left(Vector(Grant.Problem.NotPermitted(autopilot, Grant.ResearchRead.name)))
    )

  test("a backup and the safe lint fixes ask their own narrow permissions, which the owner holds"):
    assertEquals(
      LintOperations.requirements.map(_.permission),
      Vector(Permission.Name("settings.read"), Permission.Name("settings.read"), Permission.Name("lint.fix"))
    )
    assertEquals(BackupOperations.requirements.map(_.permission).headOption, Some(Permission.Name("data.backup")))
    val policy = authorizer
    assertEquals(
      policy.permissions(Principal.Local).intersect(Set(Permission.Name("data.backup"), Permission.Name("lint.fix"))),
      Set(Permission.Name("data.backup"), Permission.Name("lint.fix"))
    )
    assert(!policy.permissions(Principal.Anonymous).contains(Permission.Name("data.backup")))
    assert(!policy.permissions(Principal.Anonymous).contains(Permission.Name("lint.fix")))

  test("a system role with no permissions refuses its work, and every permission is never lent to one"):
    val configured = (written: String) =>
      SystemRolesConfig.roles(
        ConfigFactory
          .parseString(written)
          .withFallback(ConfigFactory.parseResources("reference.conf"))
          .resolve(),
        ServerPolicy.known
      )
    val emptied = configured("histmersion.agents.system-roles.library-housework.permissions = []")
      .fold(problems => fail(problems.toString), identity)
    assertEquals(emptied.of(SystemRole.LibraryHousework), Roles.Holds.Listed(Set.empty))
    assertEquals(
      configured("""histmersion.agents.system-roles.autopilot.permissions = ["*"]""").left.map(_.toVector),
      Left(Vector(SystemRoles.Problem.Every(SystemRole.Autopilot)))
    )
    assertEquals(
      configured("""histmersion.agents.system-roles.managers.permissions = ["research.delete"]""").left.map(_.toVector),
      Left(Vector(SystemRoles.Problem.Unknown(SystemRole.Managers, Roles.Permission("research.delete"))))
    )
