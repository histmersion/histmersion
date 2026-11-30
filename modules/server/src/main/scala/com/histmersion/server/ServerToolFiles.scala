package com.histmersion
package server
import com.histmersion.util.problem.Problem

import com.histmersion.config.AppConfig
import com.histmersion.domain.library.ingest.{ToolFiles, Upload}
import com.histmersion.util.storage.SafePath

import java.nio.file.Files
import com.histmersion.util.storage.HandedFile
import com.histmersion.lint.{atBoundary, movesTo, BoundaryKind, FeaturePlace}
import com.histmersion.lint.{tolerated, LintRule}

@atBoundary(BoundaryKind.Process, "reads the file named by the MCP ingest tool, inside the allowed directory")
@movesTo(FeaturePlace.Server)
final class ServerToolFiles(cfg: () => AppConfig) extends ToolFiles:
  @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
  def file(path: ToolFiles.Path): Either[Problem, Option[Upload]] =
    cfg().corpus.dir.configured
      .flatMap(root => SafePath.confine(SafePath.Base(root.value), SafePath.Candidate(path.value)))
      .map(f => Option.when(Files.isRegularFile(f))(Upload.handed(HandedFile.snapshot(f.toFile))))
