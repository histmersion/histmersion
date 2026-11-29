package com.histmersion
package domain.library.sources

import io.github.iltotore.iron.constraint.any.Pure

trait SourceOriginals:
  def find(plan: SourceDeletePlan): List[SourceOriginals.FoundFile]

  def remove(files: List[SourceOriginals.RemoveFiles]): List[SourceOriginals.RemovedFile]

object SourceOriginals:
  type FoundFile = FoundFile.T
  object FoundFile extends Newtype[String, Pure]
  type RemovedFile = RemovedFile.T
  object RemovedFile extends Newtype[String, Pure]
  type RemoveFiles = RemoveFiles.T
  object RemoveFiles extends Newtype[String, Pure]
