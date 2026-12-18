package com.histmersion
package domain.automation.agents.generation

import domain.kernel.problem.{Outcome, Problem}
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

final case class AgentTree(definitions: Canonical.Hash, runtimes: Vector[AgentRuntime], files: Vector[AgentTree.File])

object AgentTree:
  final case class File(path: Path, text: Text)

  final case class Written(
      definitions: Canonical.Hash,
      runtimes: Vector[AgentRuntime],
      files: Count,
      written: Count,
      removed: Count
  ) derives CanEqual

  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    private[generation] def of(raw: Int): Count = carry(raw)
    extension (count: Count) private[generation] def number: Int = unwrap(count)

  enum Refused extends Problem derives CanEqual:
    case Unconfined(path: Path)
    case Unwritable(path: Path)

    def outcome: Outcome = Outcome.Fault

  type Path = Path.T
  object Path extends Newtype[String, Pure]:
    private[generation] def of(raw: String): Path = carry(raw)
    extension (path: Path) private[generation] def text: String = unwrap(path)

  type Text = Text.T
  object Text extends Newtype[String, Pure]:
    private[generation] def of(raw: String): Text = carry(raw)
    extension (text: Text) private[generation] def written: String = unwrap(text)

  private[generation] def of(
      definitions: Canonical.Hash,
      runtimes: Vector[AgentRuntime],
      files: Map[String, String]
  ): AgentTree =
    AgentTree(
      definitions,
      runtimes,
      files.toVector.sortBy(_._1).map((path, text) => File(Path.of(path), Text.of(text)))
    )
