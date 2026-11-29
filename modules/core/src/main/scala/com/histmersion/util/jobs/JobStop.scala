package com.histmersion
package util.jobs

import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.Prefix, "pending G9 (namespaces, not prefixes)")
enum JobStop derives CanEqual:
  case Pause, Cancel
