package com.histmersion
package plugins.gazetteers

import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.G9Prefix, "pending G9 (namespaces, not prefixes)")
final class AwmcPlugin extends GazetteerPlugin("gazetteer-awmc", "awmc", Awmc)
