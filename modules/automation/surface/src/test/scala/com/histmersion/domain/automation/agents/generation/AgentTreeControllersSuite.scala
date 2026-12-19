package com.histmersion
package domain.automation.agents.generation

import api.automation.agents.AgentTrees
import api.kernel.Markdown
import domain.kernel.problem.Problems
import util.storage.Root

import munit.FunSuite

import java.util.concurrent.atomic.AtomicReference

final class AgentTreeControllersSuite extends FunSuite:
  final private class Recorded extends TreeGenerator:
    private val recorded: AtomicReference[Vector[(Vector[AgentRuntime], Option[Root])]] = AtomicReference(Vector.empty)
    def asked: Vector[(Vector[AgentRuntime], Option[Root])] = recorded.get()
    def generate(runtimes: Vector[AgentRuntime], out: Option[Root]): Either[Problems, TreeGenerator.Generated] =
      val _ = recorded.updateAndGet(_ :+ (runtimes -> out))
      Right(
        TreeGenerator.Generated(
          out.getOrElse(Root("/data/agents")),
          AgentTree.Written(
            Canonical.Hash.of("definitions"),
            runtimes,
            files = AgentTree.Count.of(7),
            written = AgentTree.Count.of(3),
            removed = AgentTree.Count.of(1)
          )
        )
      )

  test("at start the three runtimes are generated into the configured directory only when asked, as master"):
    val generator = Recorded()
    val controllers = AgentTreeControllers(generator)
    assertEquals(controllers.started(AgentGeneration.AtStart.Leave), None)
    assertEquals(generator.asked, Vector.empty)
    assert(controllers.started(AgentGeneration.AtStart.Generate).exists(_.isRight))
    assertEquals(generator.asked, Vector(AgentRuntime.generated -> None))

  test("no runtime asked generates all three into the configured directory"):
    val generator = Recorded()
    val answer = AgentTreeControllers(generator).generate(AgentTrees.Generate(runtimes = None, out = None))
    assertEquals(generator.asked, Vector(AgentRuntime.generated -> None))
    assertEquals(
      answer.map(_.markdown),
      Right(
        Markdown.lines(
          Vector(
            "Generated claude-code, codex, opencode in /data/agents: 7 file(s), 3 written, 1 removed " +
              s"(definitions ${Canonical.Hash.of("definitions").text.take(12)})."
          )
        )
      )
    )

  test("the asked runtimes and directory reach the generator in the order asked"):
    val generator = Recorded()
    val answer = AgentTreeControllers(generator).generate(
      AgentTrees.Generate(
        runtimes = Some(Vector(AgentTrees.Runtime("opencode"), AgentTrees.Runtime("claude-code"))),
        out = Some(AgentTrees.Out("/tmp/elsewhere"))
      )
    )
    assertEquals(
      generator.asked,
      Vector(Vector(AgentRuntime.Opencode, AgentRuntime.ClaudeCode) -> Some(Root("/tmp/elsewhere")))
    )
    assertEquals(answer.map(_.dir), Right(AgentTrees.Dir("/tmp/elsewhere")))
    assertEquals(
      answer.map(_.runtimes),
      Right(Vector(AgentTrees.Runtime("opencode"), AgentTrees.Runtime("claude-code")))
    )

  test("every runtime that is not generated is refused, naming the three that are, and nothing is written"):
    val generator = Recorded()
    val known = Vector(AgentTrees.Runtime("claude-code"), AgentTrees.Runtime("codex"), AgentTrees.Runtime("opencode"))
    val answer = AgentTreeControllers(generator).generate(
      AgentTrees.Generate(
        runtimes = Some(Vector(AgentTrees.Runtime("api"), AgentTrees.Runtime("codex"), AgentTrees.Runtime("gemini"))),
        out = None
      )
    )
    assertEquals(
      answer.left.map(_.toVector),
      Left(
        Vector(
          AgentTreeControllers.Problem.UnknownRuntime(AgentTrees.Runtime("api"), known),
          AgentTreeControllers.Problem.UnknownRuntime(AgentTrees.Runtime("gemini"), known)
        )
      )
    )
    assertEquals(generator.asked, Vector.empty)
