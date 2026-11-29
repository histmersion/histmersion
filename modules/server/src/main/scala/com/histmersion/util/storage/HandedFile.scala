package com.histmersion
package util.storage

import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

type HandedFile = java.io.File

object HandedFile:
  final case class Snapshot(name: Snapshot.Name, size: Snapshot.Size, bytes: ByteSource)

  object Snapshot:
    type Name = Name.T
    object Name extends Newtype[String, Pure]
    type Size = Size.T
    object Size extends Newtype[Long, Pure]

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def snapshot(file: HandedFile): Snapshot =
    Snapshot(Snapshot.Name(file.getName), Snapshot.Size(file.length()), source(file))
  def source(file: HandedFile): ByteSource = ByteSource.file(file.toPath)
