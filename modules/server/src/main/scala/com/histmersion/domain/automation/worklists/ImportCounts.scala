package com.histmersion
package domain.automation.worklists

import io.github.iltotore.iron.constraint.any.Pure

final private[worklists] case class ImportCounts(written: ImportCounts.Written, removed: ImportCounts.Removed)

private[worklists] object ImportCounts:
  type Written = Written.T
  object Written extends Newtype[Int, Pure]
  type Removed = Removed.T
  object Removed extends Newtype[Int, Pure]
