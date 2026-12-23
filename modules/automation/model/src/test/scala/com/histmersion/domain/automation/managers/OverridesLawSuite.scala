package com.histmersion
package domain.automation.managers

import domain.automation.agents.{AgentRole, RunOptions}
import domain.automation.models.ModelRef

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

final class OverridesLawSuite extends FunSuite:
  private val config = Manager.Config.empty
    .modify(_.models)
    .setTo(
      Some(
        Vector(
          Manager.Config.Override(AgentRole.Reviewer.name, ModelRef.Wire("local:first")),
          Manager.Config.Override(AgentRole.Reviewer.name, ModelRef.Wire("local:second")),
          Manager.Config.Override(AgentRole.Writer.name, ModelRef.Wire("local:writing")),
          Manager.Config.Override(AgentRole.Planner.name, ModelRef.Wire("unreadable"))
        )
      )
    )

  test("a manager's overrides reach only the roles the item uses, the first per role, unreadable ones dropped"):
    val found = Supervisor.overrides(config, Vector(AgentRole.Reviewer, AgentRole.Planner))
    assertEquals(found.map(_.role), Vector(AgentRole.Reviewer))
    assertEquals(found.flatMap(_.model.models.map(_.wire)), Vector(ModelRef.Wire("local:first")))

  test("a modelled run keeps every option it was given and carries exactly the overrides"):
    val roles = Vector(AgentRole.Reviewer, AgentRole.Writer)
    val chosen = RunOptions.none.modify(_.fix).setTo(Some(RunOptions.Switch.On))
    val modelled = Supervisor.modelled(config, roles, chosen)
    assertEquals(modelled.modelFor, Supervisor.overrides(config, roles))
    assertEquals(modelled.modify(_.modelFor).setTo(chosen.modelFor), chosen)
    assertEquals(Supervisor.modelled(config, roles, modelled), modelled)

  test("no overrides, or no roles, give none"):
    assertEquals(Supervisor.overrides(Manager.Config.empty, Vector(AgentRole.Reviewer)), Vector.empty)
    assertEquals(Supervisor.overrides(config, Vector.empty), Vector.empty)
