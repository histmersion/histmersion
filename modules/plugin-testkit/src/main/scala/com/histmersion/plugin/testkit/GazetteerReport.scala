package com.histmersion
package plugin.testkit

import domain.kernel.problem.Problems
import plugin.api.GazetteerPlace

final case class GazetteerReport(
    accepted: Vector[GazetteerPlace],
    refused: Vector[Problems],
    failure: Option[Problems],
    log: Vector[LogLine],
    requests: Vector[PluginHarness.Request]
)
