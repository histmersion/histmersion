package com.histmersion
package domain.library.acquisition

import com.histmersion.pluginhost.OaFetcher

import com.histmersion.config.*
import com.histmersion.domain.*
import io.github.iltotore.iron.constraint.any.Pure

final case class AcquireClients(
    discovery: DiscoveryClient,
    citations: CitationsClient,
    oa: OaFetcher,
    wiki: WikiClient,
    retractionWatch: RetractionWatchClient,
    indexes: List[ScholarlyIndex] = Nil,
    alerts: CitationAlerts = NoAlerts,
    generation: AcquireClients.Generation = AcquireClients.Generation("")
)

object AcquireClients:
  type Generation = Generation.T
  object Generation extends Newtype[String, Pure]
