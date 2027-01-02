package com.histmersion
package server

import domain.automation.agents.{AgentDefinition, AgentRole}
import domain.automation.workflows.ObjectiveProgress

import munit.FunSuite

import scala.concurrent.duration.FiniteDuration

final class AutomationRegistrySuite extends FunSuite:
  override val munitTimeout: FiniteDuration = FiniteDuration(3, "min")

  private def answer(name: String): Vector[String] =
    DataOracle.resource(s"m9/frozen/$name").linesIterator.toVector

  test("workflows.txt: every bundled agent definition and the tools its type grants, in the reference's order"):
    val generated = AgentDefinition.bundled
      .sortBy(_.name)(using AgentDefinition.Name.listed)
      .map(definition => s"agent ${definition.name}\ttools=${definition.tools.mkString(",")}")
    assertEquals(generated, answer("automation/workflows.txt").filter(_.startsWith("agent ")))

  test("the composition registers each objective once, research's articles and the library's sources among them"):
    val registry = TestResearchComposition(TestResearchDefaults.bundled, Vector.empty, TestResearchDefaults.owner)
    val registered = registry.agentRegistryWith(None).contributions.objectives.map(_.objective)
    assertEquals(registered.distinct, registered)
    assert(registered.contains(ObjectiveProgress.Objective("articles")), registered)
    assert(registered.contains(ObjectiveProgress.Objective("sources")), registered)

  test("engine.txt: the roster's roles are every role, in the engine's order"):
    val roles = AgentRole.values.toVector.map(_.name).mkString(",")
    assertEquals(Vector(s"roster roles\t$roles"), answer("registries/engine.txt").filter(_.startsWith("roster roles")))
