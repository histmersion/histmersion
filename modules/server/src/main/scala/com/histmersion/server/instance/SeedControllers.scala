package com.histmersion
package server.instance

import com.histmersion.util.problem.{Legacy, Problem}
import io.scalaland.chimney.dsl.*
import com.histmersion.api.library.{SeedRequest, SeedResult}
import com.histmersion.domain.library.ingest.SeedImport
import com.histmersion.util.storage.SafePath
import com.histmersion.server.{Deps, SeedNoteFiles}

import java.nio.file.Files
import com.histmersion.api.Api
import com.histmersion.util.data.maintenance.WriteGate
import com.histmersion.domain.library.ingest.SeedFolder
import com.histmersion.domain.Creator
import com.histmersion.lint.{tolerated, LintRule}

final class SeedControllers(deps: Deps, importer: => SeedImport):
  private def cfg = deps.cfg

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(
    LintRule.G44Conversion,
    "pending G44 (a controller hands the wire value to the domain's parse, not .value)"
  )
  private def corpusRoot: Either[Problem, SafePath.Base] =
    cfg.corpus.dir.configured.map(dir => SafePath.Base(dir.value))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(
    LintRule.G44Conversion,
    "pending G44 (a controller hands the wire value to the domain's parse, not .value)"
  )
  @tolerated(LintRule.G60FromString, "pending G60 (problems built from cases, not text)")
  def seed(req: SeedRequest)(using Creator.New): Either[Api.Error, SeedResult] =
    deps.maintenance.guard(WriteGate.OperationName("seed")):
      corpusRoot
        .flatMap { root =>
          val asked = Option(req.dir).map(_.value.trim).filter(_.nonEmpty).getOrElse(root.value)
          SafePath.confine(root, SafePath.Candidate(asked)).map(root -> _)
        }
        .left
        .map(p => Api.Error(p))
        .flatMap { (root, dir) =>
          if !Files.isDirectory(dir) then
            Left(Api.Error(Problem.Unclassified(Legacy.Text(s"not a directory on the server: $dir"))))
          else
            Right(
              importer.run(
                SeedNoteFiles(dir, Some(root))(using deps.textFiles),
                (if req.force.force then SeedImport.RunForce.Force else SeedImport.RunForce.Safe),
                SeedFolder.MaxBytes(cfg.limits.assetBytes.value)
              )
            )
        }
