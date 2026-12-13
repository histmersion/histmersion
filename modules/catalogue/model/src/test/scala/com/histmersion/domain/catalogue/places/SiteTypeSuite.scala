package com.histmersion
package domain.catalogue.places

import domain.catalogue.places.refinement.SiteType

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

final class SiteTypeSuite extends FunSuite:
  private def empty: SiteType.Attributes =
    SiteType.Attributes(stored = None, featureTypes = None, fcode = None, p31 = Vector.empty, importedClass = None)

  test("every classification word maps back to its type"):
    assertEquals(SiteType.Kind.classifications.toSet, SiteType.Kind.values.toSet)
    assertEquals(SiteType.Kind.classifications.size, SiteType.Kind.values.length)
    SiteType.Kind.classifications.foreach { kind =>
      kind.pleiades.foreach(word =>
        assertEquals(
          SiteType.of(Place.Kind("site"), empty.modify(_.featureTypes).setTo(Some(SiteType.Token.lifted(word)))),
          Some(kind)
        )
      )
      kind.geonames.foreach(word =>
        assertEquals(
          SiteType.of(Place.Kind("site"), empty.modify(_.fcode).setTo(Some(SiteType.Token.lifted(word)))),
          Some(kind)
        )
      )
      kind.wikidata.foreach(word =>
        assertEquals(
          SiteType.of(Place.Kind("site"), empty.modify(_.p31).setTo(Vector(SiteType.Token.lifted(word)))),
          Some(kind)
        )
      )
    }

  test("stored, Pleiades, GeoNames, own classes and imported class retain their precedence"):
    assertEquals(
      SiteType.of(
        Place.Kind("site"),
        SiteType.Attributes(
          stored = Some(SiteType.Token("bridge")),
          featureTypes = Some(SiteType.Token("palace")),
          fcode = Some(SiteType.Token("S.TMB")),
          p31 = Vector(SiteType.Token("Q44539")),
          importedClass = Some(SiteType.Token("Q486972"))
        )
      ),
      Some(SiteType.Kind.Bridge)
    )
    assertEquals(
      SiteType.of(
        Place.Kind("site"),
        empty.modify(_.featureTypes).setTo(Some(SiteType.Token(" settlement, TEMPLE-2, palace ")))
      ),
      Some(SiteType.Kind.Palace)
    )
    assertEquals(
      SiteType.of(
        Place.Kind("site"),
        empty
          .modify(_.fcode)
          .setTo(Some(SiteType.Token(" p.ppl ")))
          .modify(_.p31)
          .setTo(Vector(SiteType.Token("Q44539")))
      ),
      Some(SiteType.Kind.Settlement)
    )
    assertEquals(
      SiteType.of(
        Place.Kind("site"),
        empty
          .modify(_.p31)
          .setTo(Vector(SiteType.Token("Q486972"), SiteType.Token("Q44539")))
          .modify(_.importedClass)
          .setTo(Some(SiteType.Token("Q16560")))
      ),
      Some(SiteType.Kind.Sanctuary)
    )
    assertEquals(
      SiteType.of(
        Place.Kind("site"),
        empty
          .modify(_.stored)
          .setTo(Some(SiteType.Token("unknown")))
          .modify(_.importedClass)
          .setTo(Some(SiteType.Token(" Q12280 ")))
      ),
      Some(SiteType.Kind.Bridge)
    )
    assertEquals(SiteType.of(Place.Kind("region"), empty.modify(_.stored).setTo(Some(SiteType.Token("bridge")))), None)
