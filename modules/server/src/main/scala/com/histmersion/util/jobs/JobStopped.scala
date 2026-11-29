package com.histmersion
package util.jobs

import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.Prefix, "pending G9 (namespaces, not prefixes)")
@tolerated(LintRule.SilentInterp, "pending G35 (a vocabulary renders through its wire string)")
final class JobStopped(val stop: JobStop) extends RuntimeException(s"stopped: $stop", null, false, false)
