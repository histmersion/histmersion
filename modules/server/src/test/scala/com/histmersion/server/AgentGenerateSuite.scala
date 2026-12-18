package com.histmersion
package server

import api.automation.agents.{AgentOperations, AgentTrees}
import api.kernel.operation.Surface
import domain.kernel.principal.Principal
import util.storage.{Files, Key, Location}

import munit.FunSuite

final class AgentGenerateSuite extends FunSuite:
  private def composition =
    TestComposition(LibraryOracleServer.bundled, Vector.empty, TestComposition.owner).composition

  test("generate writes the three runtimes' trees from the bundled definitions into the directory asked"):
    val outcome = Files.temporary(Location.Scratch) {
      val store = summon[Files]
      val out = AgentTrees.Out.lift.carried(store.path(Key.Root))
      val asked = AgentTrees.Generate(runtimes = None, out = Some(out))
      val first = composition.agentHandlers.answer(AgentOperations.Generate, asked, Principal.Local)
      val again = composition.agentHandlers.answer(AgentOperations.Generate, asked, Principal.Local)
      val written = Vector(Key("manifest.json"), Key("claude-code"), Key("codex"), Key("opencode")).map(store.exists)
      (first, again, written, AgentTrees.Dir.lift.carried(out))
    }
    val (first, again, written, dir) = outcome.fold(problems => fail(problems.toString), identity)
    val answer = first.fold(problems => fail(problems.toString), identity)
    assertEquals(
      answer.runtimes,
      Vector(AgentTrees.Runtime("claude-code"), AgentTrees.Runtime("codex"), AgentTrees.Runtime("opencode"))
    )
    assertEquals(answer.dir, dir)
    assertEquals(answer.written, answer.files)
    assertEquals(answer.removed, AgentTrees.Count(0))
    assertEquals(written, Vector(true, true, true, true))
    assertEquals(
      again.map(second => (second.files, second.written, second.removed)),
      Right((answer.files, AgentTrees.Count(0), AgentTrees.Count(0)))
    )

  test("generate needs settings.write, and is served on REST and the CLI as master served it, not on MCP"):
    val asked = AgentTrees.Generate(runtimes = Some(Vector(AgentTrees.Runtime("codex"))), out = None)
    assert(composition.agentHandlers.answer(AgentOperations.Generate, asked, Principal.Anonymous).isLeft)
    assertEquals(
      AgentOperations.operation(AgentOperations.Generate).surfaces.offered,
      Vector(Surface.Rest, Surface.Cli)
    )
