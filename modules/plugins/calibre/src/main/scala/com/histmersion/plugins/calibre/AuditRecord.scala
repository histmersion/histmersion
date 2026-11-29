package com.histmersion
package plugins.calibre

import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

final case class AuditRecord(
    citekey: AuditRecord.Citekey,
    calibreId: AuditRecord.CalibreId,
    title: AuditRecord.Title,
    authors: List[AuditRecord.Authors],
    year: Option[AuditRecord.Year]
)

object AuditRecord:
  type Citekey = Citekey.T
  object Citekey extends Newtype[String, Pure]
  export AuditFinding.CalibreId
  type Title = Title.T
  object Title extends Newtype[String, Pure]
  type Authors = Authors.T
  object Authors extends Newtype[String, Pure]
  type Year = Year.T
  object Year extends Newtype[Int, Pure]
