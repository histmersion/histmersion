package com.histmersion
package pluginresolver

import java.nio.file.Path
import scala.jdk.CollectionConverters.*
import io.github.iltotore.iron.constraint.any.Pure

final case class ResolveRequest(
    kit: Path,
    lib: Path,
    histmersionRepo: Option[Path],
    repositories: List[RepositoryUrl],
    check: ResolveRequest.Check,
    jars: List[Path],
    cache: Option[Path] = None
)

object ResolveRequest:
  type Check = Check.T
  object Check extends Newtype[Boolean, Pure]
