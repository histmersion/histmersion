package com.histmersion.domain.library.search

import com.histmersion.domain.library.findings.Finding
import com.histmersion.domain.library.sources.Source

final case class Spot(finding: Finding, source: Source)
