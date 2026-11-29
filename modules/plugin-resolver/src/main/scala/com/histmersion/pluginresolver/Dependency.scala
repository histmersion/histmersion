package com.histmersion
package pluginresolver

import io.github.iltotore.iron.*
import io.github.iltotore.iron.constraint.all.*

import java.nio.file.Path
import com.histmersion.lint.{tolerated, LintRule}

final case class Dependency(coordinates: ModuleCoordinates, file: Path, neededBy: List[Dependency.NeededBy]):
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def libName: Resolver.FileName =
    Resolver.FileName(s"${coordinates.key.group.value}-${file.getFileName.toString}")

object Dependency:
  export Resolver.FileName as NeededBy
