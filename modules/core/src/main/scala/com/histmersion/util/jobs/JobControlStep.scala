package com.histmersion
package util.jobs

import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.Direction, "pending G12 (a domain names only lower places)")
@tolerated(LintRule.Prefix, "pending G9 (namespaces, not prefixes)")
enum JobControlStep:
  case Run(action: JobAction)

  case RequestStop(stop: JobStop)

  case Resume

  case CancelNow
