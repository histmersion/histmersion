package com.histmersion
package domain.catalogue.places

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import java.util.Locale

enum SiteType derives CanEqual:
  case Palace, Sanctuary, Theatre, Burial, Fortification, Tower, Mine, Port, Shipwreck, Cave, Monument, Villa, Aqueduct,
    Bridge, Infrastructure, Settlement, Findspot

  private[catalogue] def wire: String = toString.toLowerCase(Locale.ROOT)

  private[catalogue] def pleiades: Vector[String] = (this match
    case Palace        => "palace"
    case Sanctuary     => "temple,sanctuary,church,shrine,monastery,mosque,synagogue,mithraeum,basilica,altar,oracle"
    case Theatre       => "theatre,theater,amphitheatre,amphitheater,odeon,circus,stadium,hippodrome"
    case Burial        => "tomb,tumulus,cemetery,necropolis,pyramid,mausoleum,catacomb"
    case Fortification =>
      "fort,fortlet,tower-defensive,fortified-settlement,city-gate,city-wall,fortress,castle,camp,hillfort,wall,acropolis"
    case Tower          => ""
    case Mine           => "mine,quarry"
    case Port           => "port,harbor,harbour,anchorage,lighthouse"
    case Shipwreck      => "shipwreck,wreck"
    case Cave           => "cave,grotto"
    case Monument       => "monument,megalith,arch,stele,obelisk,statue,column"
    case Villa          => "townhouse,villa,farmstead,estate"
    case Aqueduct       => "aqueduct"
    case Bridge         => "bridge"
    case Infrastructure => "road,station,milestone,canal,dam,cistern,pass,bath"
    case Settlement     => "settlement,urban,town,city,village,settlement-modern,polis,tell"
    case Findspot       => "findspot,archaeological-site,rock-art,inscription,hoard"
  ).split(",").toVector.filter(_.nonEmpty)

  private[catalogue] def geonames: Vector[String] = (this match
    case Palace         => "S.PAL"
    case Sanctuary      => "S.TMPL,S.CH,S.MSTY,S.MSQE,S.SHRN,S.CTRR"
    case Theatre        => "S.AMTH,S.THTR,S.STDM"
    case Burial         => "S.TMB,S.CMTY,S.PYR,S.PYRS,S.GRVE"
    case Fortification  => "S.CSTL,S.FT,S.WALLA"
    case Tower          => "S.TOWR"
    case Mine           => "S.MNA,S.MN,S.MNQR,S.MNAU,S.MNCU,S.MNFE,S.QUAR"
    case Port           => "L.PRT,S.HBR,H.HBR,S.LTHSE"
    case Shipwreck      => "H.WRCK,S.WRCK"
    case Cave           => "S.CAVE,H.CAVE,T.CAVE"
    case Monument       => "S.MNMT"
    case Villa          => ""
    case Aqueduct       => "S.AQDT"
    case Bridge         => "S.BDG"
    case Infrastructure => "R.RD,R.RDA"
    case Settlement     => ""
    case Findspot       => "S.RUIN,S.ANS,S.HSTS"
  ).split(",").toVector.filter(_.nonEmpty)

  private[catalogue] def wikidata: Vector[String] = (this match
    case Palace    => "Q16560"
    case Sanctuary =>
      "Q44539,Q29553,Q16970,Q697295,Q44613,Q32815,Q34627,Q1088552,Q24398318,Q267596,Q108325,Q2031836,Q2977"
    case Theatre       => "Q54831,Q24354"
    case Burial        => "Q381885,Q39614,Q200141,Q34023,Q5737,Q12516,Q173387,Q162875,Q10521078"
    case Fortification =>
      "Q57821,Q1785071,Q23413,Q744099,Q88291,Q16748868,Q192601,Q57831,Q82117,Q57346,Q947103,Q20034791,Q81917,Q91312"
    case Tower          => "Q12518,Q853854,Q200334,Q48356"
    case Mine           => "Q820477,Q188040"
    case Port           => "Q44782,Q283202"
    case Shipwreck      => "Q852190"
    case Cave           => "Q35509,Q1149405"
    case Monument       => "Q4989906,Q164240,Q101659,Q193475,Q1935728,Q170980,Q179700"
    case Villa          => "Q3947,Q3950,Q918230,Q131596"
    case Aqueduct       => "Q474"
    case Bridge         => "Q12280"
    case Infrastructure => "Q34442"
    case Settlement     => "Q486972,Q15661340,Q515,Q15253706,Q755017,Q532,Q3957,Q1549591,Q5084,Q148837"
    case Findspot       => "Q1211146,Q839954"
  ).split(",").toVector.filter(_.nonEmpty)

object SiteType:
  type Token = Token.T
  object Token extends Newtype[String, Pure]:
    private[catalogue] def lifted(raw: String): Token = carry(raw)
    private[catalogue] def rawOf(value: Token): String = unwrap(value)

  final case class Attributes(
      stored: Option[Token],
      featureTypes: Option[Token],
      fcode: Option[Token],
      p31: Vector[Token],
      importedClass: Option[Token]
  )

  trait Decoder:
    def of(place: Place): Option[SiteType]

  def of(kind: Place.Kind, attributes: Attributes): Option[SiteType] =
    if kind != Place.Kind("site") && kind != Place.Kind("feature") then None
    else
      val types = attributes.featureTypes.toVector.flatMap(t =>
        Token.rawOf(t).toLowerCase(Locale.ROOT).split(",").map(_.trim.replaceAll("-\\d+$", ""))
      )
      val code = attributes.fcode.map(t => Token.rawOf(t).trim.toUpperCase(Locale.ROOT))
      val classes = attributes.p31.map(t => Token.rawOf(t).trim)
      attributes.stored
        .flatMap(t => values.find(_.wire == Token.rawOf(t)))
        .orElse(values.find(t => t.pleiades.exists(types.contains)))
        .orElse(
          code.flatMap(c => values.find(_.geonames.contains(c)).orElse(Option.when(c.startsWith("P."))(Settlement)))
        )
        .orElse(values.find(t => t.wikidata.exists(classes.contains)))
        .orElse(attributes.importedClass.flatMap(c => values.find(_.wikidata.contains(Token.rawOf(c).trim))))
