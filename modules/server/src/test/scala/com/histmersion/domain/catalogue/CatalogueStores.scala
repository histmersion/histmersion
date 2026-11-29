package com.histmersion
package domain.catalogue

import com.histmersion.domain.catalogue.events.{CorrectionService, EventImportService, EventService}
import com.histmersion.domain.catalogue.evidence.{AttestationService, EventLinkService, LeadService}
import com.histmersion.domain.catalogue.periods.PeriodService
import com.histmersion.domain.catalogue.places.{PlaceService, SiteTypeService}

trait CatalogueStores:
  def periods: PeriodService
  def attestations: AttestationService
  def events: EventService
  def corrections: CorrectionService
  def eventImports: EventImportService
  def eventLinks: EventLinkService
  def leads: LeadService
  def siteTypes: SiteTypeService
  def places: PlaceService

  def source(citekey: String): Unit

  def site(id: String, onMap: Boolean, cls: Option[String]): Unit

  def seedRows(): List[String]
