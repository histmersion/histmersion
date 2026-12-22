package com.histmersion
package server

import api.automation.agents.{RunInfo, RunOperations}
import api.automation.models.{QuotaGuardInfo, QuotaGuardOperations}
import api.kernel.operation.{Command, Surface}
import kernel.boundary.text.Show.shown
import operations.registry.ToolInput

import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import munit.FunSuite

import java.nio.charset.StandardCharsets.UTF_8

final class RunCatalogueSuite extends FunSuite:
  test("the complete step schema retains the adopted prompt hash"):
    val actual = ToolInput.of(summon[KindlingsSchema[RunInfo.Step]].schema).shown
    val stream = getClass.getResourceAsStream("/contract/run-step-schema.json")
    val expected = try String(stream.readAllBytes(), UTF_8)
    finally stream.close()
    assertNoDiff(actual + "\n", expected)

  test("the typed list query schema matches its generated contract snapshot"):
    val actual = ToolInput.of(summon[KindlingsSchema[RunInfo.ListQuery]].schema).shown
    val stream = getClass.getResourceAsStream("/contract/run-list-schema.json")
    val expected = try String(stream.readAllBytes(), UTF_8)
    finally stream.close()
    assertNoDiff(actual + "\n", expected)

  test("the run operation paths, permissions and offered surfaces match the contract snapshot"):
    val lines = RunOperations.operations.map { entry =>
      val operation = RunOperations.operation(entry.declared)
      val command = RunOperations.command(entry.declared)
      val path = command.path
        .map(segment =>
          segment.role match
            case Command.Segment.Role.Fixed   => segment.text.shown
            case Command.Segment.Role.Capture => s"{${segment.text.shown}}"
        )
        .mkString("/", "/", "")
      val surfaces =
        Vector(Surface.Rest, Surface.Cli, Surface.Mcp).filter(operation.surfaces.offered.contains).mkString(",")
      s"${operation.id.shown} ${Command.sent(command.method).method} $path ${command.permission.shown} $surfaces"
    }
    val stream = getClass.getResourceAsStream("/contract/run-operations.txt")
    val expected = try String(stream.readAllBytes(), UTF_8)
    finally stream.close()
    assertNoDiff(lines.mkString("\n") + "\n", expected)

  test("production publishes the run REST, MCP and CLI operations even without configured execution"):
    val composition = TestComposition("histmersion.server.port = 8000", Vector.empty, TestComposition.owner).composition
    val operations = RunOperations.operations.map(entry => RunOperations.operation(entry.declared))
    val documented = composition.documented.map(_.showShort).toSet
    assert(operations.forall(operation => documented.contains(operation.endpoint.showShort)))
    val commands = composition.listing.commands.map(_.words).toSet
    assert(
      RunOperations.operations
        .filter(entry => RunOperations.operation(entry.declared).surfaces.offered.contains(Surface.Cli))
        .forall(entry => commands.contains(RunOperations.words(entry.declared)))
    )
    val tools = composition.tools.map(_.name).toSet
    assert(tools.contains(RunOperations.operation(RunOperations.Start).id))
    assert(tools.contains(RunOperations.operation(RunOperations.Status).id))

  test("the production quota guard is documented and served only over REST"):
    val composition = TestComposition("histmersion.server.port = 8000", Vector.empty, TestComposition.owner).composition
    val operation = QuotaGuardOperations.operation(QuotaGuardOperations.Claude)
    assertEquals(operation.surfaces.offered.toSet, Set(Surface.Rest))
    assert(composition.documented.exists(_.showShort == operation.endpoint.showShort))
    assert(composition.endpoints.exists(_.endpoint.showShort == operation.endpoint.showShort))
    assert(!composition.tools.exists(_.name == operation.id))

  test("the quota guard's strict request schema matches its generated contract snapshot"):
    val actual = ToolInput.of(summon[KindlingsSchema[QuotaGuardInfo]].schema).shown
    val stream = getClass.getResourceAsStream("/contract/quota-guard-schema.json")
    val expected = try String(stream.readAllBytes(), UTF_8)
    finally stream.close()
    assertNoDiff(actual + "\n", expected)
