package com.histmersion
package server

import domain.automation.agents.{AgentDefinition, AgentRole}

import munit.FunSuite

final class AutomationRegistrySuite extends FunSuite:
  private def answer(name: String): Vector[String] =
    DataOracle.resource(s"m9/frozen/$name").linesIterator.toVector

  test("workflows.txt: every bundled agent definition and the tools its type grants, in the reference's order"):
    val generated = AgentDefinition.bundled
      .sortBy(_.name)(using AgentDefinition.Name.listed)
      .map(definition => s"agent ${definition.name}\ttools=${definition.tools.mkString(",")}")
    assertEquals(generated, answer("automation/workflows.txt").filter(_.startsWith("agent ")))

  test("engine.txt: the composition registers research's one objective"):
    val registry = TestComposition(LibraryOracleServer.bundled, Vector.empty, TestComposition.owner).composition
    assertEquals(
      Vector(s"objectives\t${registry.agentRegistry.contributions.objectives.size}"),
      answer("registries/engine.txt").filter(_.startsWith("objectives"))
    )

  test("engine.txt: the roster's roles are every role, in the engine's order"):
    val roles = AgentRole.values.toVector.map(_.name).mkString(",")
    assertEquals(Vector(s"roster roles\t$roles"), answer("registries/engine.txt").filter(_.startsWith("roster roles")))
