package com.histmersion
package plugin.testkit

import domain.kernel.problem.Problems
import plugin.api.EventCatalogue
import util.plugins.guard.CatalogueCall

final case class CatalogueReport(
    parts: Vector[EventCatalogue.ReadPart],
    pages: Vector[CatalogueCall.Page],
    accepted: Vector[CatalogueCall.Accepted],
    refused: Vector[CatalogueCall.Refused],
    leftOut: Vector[CatalogueCall.LeftOut],
    failure: Option[Problems],
    log: Vector[LogLine],
    requests: Vector[PluginHarness.Request]
)
