package com.histmersion
package domain.catalogue

import com.histmersion.domain.catalogue.events.{EventMergeRules, EventsCarried}
import com.histmersion.domain.catalogue.evidence.{AttestationMergeRules, EvidenceCarried}
import com.histmersion.domain.catalogue.periods.{PeriodMergeRules, PeriodsCarried}
import com.histmersion.domain.catalogue.places.{PlaceMergeRules, PlacesCarried}
import com.histmersion.util.data.exchange.{CarriedKind, MergeRules}

object CatalogueExchange:

  val carried: List[CarriedKind] = PlacesCarried.all ++ PeriodsCarried.all ++ EventsCarried.all ++ EvidenceCarried.all

  val mergeRules: List[MergeRules] = List(PlaceMergeRules, PeriodMergeRules, EventMergeRules, AttestationMergeRules)
