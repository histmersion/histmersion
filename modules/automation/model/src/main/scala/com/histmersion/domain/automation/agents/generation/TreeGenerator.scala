package com.histmersion
package domain.automation.agents.generation

import domain.kernel.problem.Problems
import util.storage.Root

import scala.caps.SharedCapability

trait TreeGenerator extends SharedCapability:
  def generate(runtimes: Vector[AgentRuntime], out: Option[Root]): Either[Problems, TreeGenerator.Generated]

object TreeGenerator:
  final case class Generated(dir: Root, written: AgentTree.Written)
