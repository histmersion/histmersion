package com.histmersion
package plugin.api

import scala.language.experimental.safe

trait SiteTypeRefiner:
  def requestIntervalMs: EventCatalogue.RequestIntervalMs
  def refine(sites: Vector[SiteTypeRefiner.Site], http: Http^): Either[Plugin.Failure, Vector[SiteTypeRefiner.Result]]

object SiteTypeRefiner:
  final case class Site(item: WikidataId, imported: Option[WikidataId]) derives CanEqual
  final case class Result(item: WikidataId, kind: Option[Kind]) derives CanEqual

  enum Kind derives CanEqual:
    case Settlement, Villa, Fortification, Sanctuary, Burial, Mine, Port, Infrastructure, Theatre, Findspot,
      Cave, Palace, Monument, Shipwreck, Tower, Bridge, Aqueduct

    def wire: Kind.Wire = this match
      case Settlement     => Kind.Wire("settlement")
      case Villa          => Kind.Wire("villa")
      case Fortification  => Kind.Wire("fortification")
      case Sanctuary      => Kind.Wire("sanctuary")
      case Burial         => Kind.Wire("burial")
      case Mine           => Kind.Wire("mine")
      case Port           => Kind.Wire("port")
      case Infrastructure => Kind.Wire("infrastructure")
      case Theatre        => Kind.Wire("theatre")
      case Findspot       => Kind.Wire("findspot")
      case Cave           => Kind.Wire("cave")
      case Palace         => Kind.Wire("palace")
      case Monument       => Kind.Wire("monument")
      case Shipwreck      => Kind.Wire("shipwreck")
      case Tower          => Kind.Wire("tower")
      case Bridge         => Kind.Wire("bridge")
      case Aqueduct       => Kind.Wire("aqueduct")

  object Kind:
    type Wire = Wire.T
    object Wire extends Plugin.Value[String]
