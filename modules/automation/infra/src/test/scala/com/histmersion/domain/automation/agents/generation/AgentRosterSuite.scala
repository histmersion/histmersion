package com.histmersion
package domain.automation.agents.generation

import domain.automation.agents.{AgentDefinition, AgentRole, ToolName}

import munit.FunSuite

final class AgentRosterSuite extends FunSuite:
  private def offered: Vector[ToolName] =
    AgentDefinition.bundled.flatMap(_.tools).distinct

  test("every bundled definition takes a role of the roster"):
    val read = CanonicalFiles.bundled(offered, AgentRole.values.toVector)
    assertEquals(read.map(_.definitions.map(_.name)), Right(AgentDefinition.bundled.map(_.name)))

  test("the roster's roles are master's: every role a registered workflow runs, and the probe"):
    assertEquals(
      AgentRole.values.toVector.map(_.name),
      Vector(
        AgentRole.Name("extractor"),
        AgentRole.Name("reviewer"),
        AgentRole.Name("cold-reader"),
        AgentRole.Name("skeptic"),
        AgentRole.Name("fixer"),
        AgentRole.Name("planner"),
        AgentRole.Name("writer"),
        AgentRole.Name("probe")
      )
    )

  test("a definition whose role no workflow contributes is refused, naming the roles there are"):
    val without = AgentRole.values.toVector.filterNot(_ == AgentRole.Skeptic)
    val refused = CanonicalFiles.bundled(offered, without).left.map(_.toVector)
    assertEquals(
      refused,
      Left(
        Vector(
          Definition.Refused(
            Definition.File.of("agents/article-skeptic.md"),
            Definition.Flaw.RoleUnused(AgentRole.Skeptic, without)
          )
        )
      )
    )
