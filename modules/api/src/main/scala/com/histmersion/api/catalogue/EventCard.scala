package com.histmersion
package api.catalogue
import com.histmersion.api.catalogue.{
  Correction,
  EventArticleRef,
  EventCatalogueRef,
  EventDating,
  EventEdge,
  EventFindingRef,
  EventLead,
  EventLinkCandidate,
  EventParticipant,
  EventSourceRef,
  EventSummary
}
import com.histmersion.api.automation.Creation
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.Prefix, "pending G9 (namespaces, not prefixes)")
@tolerated(LintRule.G9Prefix, "pending G9 (namespaces, not prefixes)")
trait EventCard:
  def event: EventSummary
  def geometry: Option[EventGeometry.Geojson]
  def parent: Option[EventSummary]
  def children: List[EventSummary]
  def datings: List[EventDating]
  def edges: List[EventEdge]
  def participants: List[EventParticipant]
  def wikidata: Option[EventEntry.Wikidata]
  def tier: EventGeo.Tier
  def names: List[EventEntry.Names]
  def catalogue: List[EventCatalogueRef]
  def sources: List[EventSourceRef]
  def findings: List[EventFindingRef]
  def articles: List[EventArticleRef]
  def candidates: List[EventLinkCandidate]
  def leads: List[EventLead]
  def corrections: List[Correction]
  def creator: Option[Creation]
  def createdAt: Option[Creation.At]
