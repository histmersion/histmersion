package com.histmersion
package plugins.calibre

import io.github.iltotore.iron.constraint.any.Pure

enum AuditIssue(val label: AuditIssue.Label):
  case Missing extends AuditIssue(AuditIssue.Label("no such Calibre entry"))
  case Junk extends AuditIssue(AuditIssue.Label("Calibre's title or author is blank, Unknown or scraped"))
  case Title extends AuditIssue(AuditIssue.Label("titles differ"))
  case Authors extends AuditIssue(AuditIssue.Label("no author in common"))
  case Year extends AuditIssue(AuditIssue.Label("years differ"))

object AuditIssue:
  type Label = Label.T
  object Label extends Newtype[String, Pure]
