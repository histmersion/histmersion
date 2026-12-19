package com.histmersion
package domain.automation.agents.generation

import api.automation.agents.AgentTrees
import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import kernel.Newtype
import util.nonempty.NonEmptyVector
import util.storage.Root

import io.github.iltotore.iron.constraint.any.Pure

import scala.caps.SharedCapability

final class AgentTreeControllers(generator: TreeGenerator^) extends SharedCapability:
  def generate(asked: AgentTrees.Generate): Either[Problems, AgentTrees] =
    for
      runtimes <- AgentTreeControllers.runtimes(asked.runtimes.getOrElse(Vector.empty))
      generated <- generator.generate(runtimes, asked.out.map(out => Root.lift.carried(out)))
    yield AgentTreeControllers.wire(generated)

  def started(atStart: AgentGeneration.AtStart): Option[Either[Problems, AgentTrees]] = atStart match
    case AgentGeneration.AtStart.Leave    => None
    case AgentGeneration.AtStart.Generate => Some(generate(AgentTrees.Generate(runtimes = None, out = None)))

object AgentTreeControllers:
  enum Problem extends KernelProblem derives CanEqual:
    case UnknownRuntime(runtime: AgentTrees.Runtime, known: Vector[AgentTrees.Runtime])

    def outcome: Outcome = Outcome.Usage

  private type Text = Text.T
  private object Text extends Newtype[String, Pure]:
    private[AgentTreeControllers] def of(value: String): Text = carry(value)
    private[AgentTreeControllers] def written(value: Text): String = unwrap(value)

  private def named(runtime: AgentRuntime): AgentTrees.Runtime = AgentTrees.Runtime.lift.carried(Text.of(runtime.name))

  def runtimes(asked: Vector[AgentTrees.Runtime]): Either[Problems, Vector[AgentRuntime]] =
    val parsed = asked.map(runtime =>
      AgentRuntime
        .named(Text.written(Text.lift.carried(runtime)))
        .filter(AgentRuntime.generated.contains)
        .toRight(runtime)
    )
    NonEmptyVector.from(
      parsed.collect { case Left(unknown) =>
        Problem.UnknownRuntime(unknown, AgentRuntime.generated.map(named))
      }
    ) match
      case Some(unknown) => Left(unknown)
      case None          =>
        val known = parsed.collect { case Right(runtime) => runtime }
        Right(if known.isEmpty then AgentRuntime.generated else known)

  def wire(generated: TreeGenerator.Generated): AgentTrees =
    AgentTrees(
      dir = AgentTrees.Dir.lift.carried(generated.dir),
      runtimes = generated.written.runtimes.map(named),
      files = AgentTrees.Count.lift.carried(generated.written.files),
      written = AgentTrees.Count.lift.carried(generated.written.written),
      removed = AgentTrees.Count.lift.carried(generated.written.removed),
      definitions = AgentTrees.Definitions.lift.carried(generated.written.definitions)
    )
