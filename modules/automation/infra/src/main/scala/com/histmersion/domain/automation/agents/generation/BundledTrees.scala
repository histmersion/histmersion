package com.histmersion
package domain.automation.agents.generation

import domain.automation.agents.{AgentRole, ToolName}
import domain.kernel.problem.Problems
import util.runtime.Live
import util.storage.{Files, Location, Root}

import java.time.Clock

final class BundledTrees(generation: Live[AgentGeneration], homes: Root, offered: Vector[ToolName], clock: Clock)
    extends TreeGenerator:
  def generate(runtimes: Vector[AgentRuntime], out: Option[Root]): Either[Problems, TreeGenerator.Generated] =
    val dir = out.getOrElse(homes)
    for
      canonical <- CanonicalFiles.bundled(offered, AgentRole.values.toVector)
      tree <- RuntimeTrees.generated(canonical, generation.current, runtimes, canonical.known(offered).toSet)
      root <- Files.mount(Location.AgentHomes, dir)
      written <- TreeWriter.write(root, tree, clock)
    yield TreeGenerator.Generated(dir, written)
