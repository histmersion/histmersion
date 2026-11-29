package com.histmersion
package plugins.gazetteers

import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.G9Prefix, "pending G9 (namespaces, not prefixes)")
final class ChronOntologyPlugin extends GazetteerPlugin("gazetteer-chronontology", "chronontology", ChronOntology)
