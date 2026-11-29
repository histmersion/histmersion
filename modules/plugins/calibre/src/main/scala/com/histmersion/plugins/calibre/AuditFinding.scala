package com.histmersion
package plugins.calibre

import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

final case class AuditFinding(
    calibreId: AuditFinding.CalibreId,
    citekeys: List[AuditFinding.Citekeys],
    issues: List[AuditIssue],
    calibre: Option[Calibre.Book],
    record: AuditRecord
):
  def fixable: Boolean = (!issues.contains(AuditIssue.Missing))

object AuditFinding:

  type CalibreId = CalibreId.T
  @tolerated(LintRule.G9Prefix, "pending G9 (namespaces, not prefixes)")
  object CalibreId extends Newtype[Int, Pure]
  type Citekeys = Citekeys.T
  object Citekeys extends Newtype[String, Pure]
