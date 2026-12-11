package com.histmersion
package domain.library.search

import domain.library.findings.Finding
import domain.library.sources.Source

final case class Spot(finding: Finding, source: Source)
