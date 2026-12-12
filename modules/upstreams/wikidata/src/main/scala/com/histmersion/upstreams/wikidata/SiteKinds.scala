package com.histmersion
package upstreams.wikidata

import plugin.api.WikidataId
import plugin.api.SiteTypeRefiner.Kind

object SiteKinds:
  private def members(kind: Kind, ids: String): Vector[(WikidataId, Kind)] =
    ids.split(" ").toVector.map(id => WikidataId.of(id) -> kind)

  def classes: Map[WikidataId, Kind] = (
    members(Kind.Settlement, "Q486972 Q15661340 Q515 Q15253706 Q755017 Q532 Q3957 Q1549591 Q5084 Q148837") ++
      members(Kind.Villa, "Q3947 Q3950 Q918230 Q131596") ++
      members(
        Kind.Fortification,
        "Q57821 Q1785071 Q23413 Q744099 Q88291 Q16748868 Q192601 Q57831 Q82117 Q57346 Q947103 Q20034791 Q81917 Q91312"
      ) ++
      members(Kind.Tower, "Q12518 Q853854 Q200334 Q48356") ++
      members(Kind.Bridge, "Q12280") ++ members(Kind.Aqueduct, "Q474") ++
      members(Kind.Infrastructure, "Q34442") ++
      members(
        Kind.Sanctuary,
        "Q44539 Q29553 Q16970 Q697295 Q44613 Q32815 Q34627 Q1088552 Q24398318 Q267596 Q108325 Q2031836 Q2977"
      ) ++
      members(Kind.Burial, "Q381885 Q39614 Q200141 Q34023 Q5737 Q12516 Q173387 Q162875 Q10521078") ++
      members(Kind.Mine, "Q820477 Q188040") ++ members(Kind.Port, "Q44782 Q283202") ++
      members(Kind.Shipwreck, "Q852190") ++ members(Kind.Cave, "Q35509 Q1149405") ++
      members(Kind.Palace, "Q16560") ++
      members(Kind.Monument, "Q4989906 Q164240 Q101659 Q193475 Q1935728 Q170980 Q179700") ++
      members(Kind.Theatre, "Q54831 Q24354") ++ members(Kind.Findspot, "Q1211146 Q839954")
  ).toMap

  private def preference: Vector[Kind] = Vector(
    Kind.Palace,
    Kind.Sanctuary,
    Kind.Theatre,
    Kind.Burial,
    Kind.Fortification,
    Kind.Tower,
    Kind.Mine,
    Kind.Port,
    Kind.Shipwreck,
    Kind.Cave,
    Kind.Monument,
    Kind.Villa,
    Kind.Aqueduct,
    Kind.Bridge,
    Kind.Infrastructure,
    Kind.Settlement,
    Kind.Findspot
  )

  def choose(own: Vector[WikidataId], supers: Vector[WikidataId], imported: Option[WikidataId]): Option[Kind] =
    own
      .flatMap(classes.get)
      .sortBy(preference.indexOf)
      .headOption
      .orElse(supers.flatMap(classes.get).headOption)
      .orElse(imported.flatMap(classes.get))
