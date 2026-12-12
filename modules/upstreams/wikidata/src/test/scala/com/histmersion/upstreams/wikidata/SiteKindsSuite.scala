package com.histmersion
package upstreams.wikidata

import plugin.api.{SiteTypeRefiner, WikidataId}

import munit.FunSuite

final class SiteKindsSuite extends FunSuite:
  test("own types use master's specificity order before ancestor and import fallbacks"):
    assertEquals(
      SiteKinds.choose(
        own = Vector(WikidataId("Q515"), WikidataId("Q3950"), WikidataId("Q16560")),
        supers = Vector(WikidataId("Q44539")),
        imported = None
      ),
      Some(SiteTypeRefiner.Kind.Palace)
    )
    assertEquals(
      SiteKinds.choose(own = Vector.empty, supers = Vector(WikidataId("Q12516")), imported = Some(WikidataId("Q515"))),
      Some(SiteTypeRefiner.Kind.Burial)
    )
    assertEquals(
      SiteKinds.choose(own = Vector.empty, supers = Vector.empty, imported = Some(WikidataId("Q532"))),
      Some(SiteTypeRefiner.Kind.Settlement)
    )
