package com.histmersion
package domain.library.workflows

import com.histmersion.domain.library.Source

final case class Geocoded(findings: List[Source.Finding.Input], choices: List[GeocodeChoice])
