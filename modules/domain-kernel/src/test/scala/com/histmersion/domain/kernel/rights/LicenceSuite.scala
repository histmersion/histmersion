package com.histmersion
package domain.kernel.rights

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

final class LicenceSuite extends FunSuite:
  test("inherited figure statements use the stored SQL space trimming without reclassifying rights"):
    assertEquals(Licence.Statement.inherited(Licence.Statement("  CC BY 4.0  ")), Some(Licence.Statement("CC BY 4.0")))
    assertEquals(Licence.Statement.inherited(Licence.Statement("   ")), None)
    assertEquals(Licence.Statement.inherited(Licence.Statement("")), None)
    assertEquals(Licence.Statement.inherited(Licence.Statement("\t")), Some(Licence.Statement("\t")))

  test("every family round trips through its stored spelling and only reusable families can be allowed"):
    Licence.Family.values.foreach { family =>
      assertEquals(Licence.Family.from(Licence.Family.wire(family)), Some(family))
      assertEquals(
        Licence.allowed(Licence.classify(Licence.Statement.from(spelling(family))), Set(family)),
        !family.never
      )
    }
    assertEquals(Licence.Family.allowable.size, 9)
    assertEquals(Licence.Family.from(Licence.Family.Wire("CC-BY")), None)

  test("names normalize versions, ports, spacing and family variants as master does"):
    val cases = Vector(
      "CC BY-SA 3.0 de" -> ("CC-BY-SA-3.0-DE", Licence.Family.CcBySa),
      "cc-by-sa-3" -> ("CC-BY-SA-3.0", Licence.Family.CcBySa),
      "CC_BY_SA_2.5" -> ("CC-BY-SA-2.5", Licence.Family.CcBySa),
      "CC BY-NC 4.0" -> ("CC-BY-NC-4.0", Licence.Family.CcByNc),
      "cc-by-nc-nd-3.0-us" -> ("CC-BY-NC-ND-3.0-US", Licence.Family.CcByNcNd),
      "PD-old" -> ("public-domain", Licence.Family.PublicDomain),
      "cc-zero" -> ("CC0-1.0", Licence.Family.Cc0),
      "GFDL-1.2" -> ("GFDL", Licence.Family.Gfdl),
      "© Zq Museum" -> ("all-rights-reserved", Licence.Family.AllRightsReserved),
      "Attribution" -> ("attribution", Licence.Family.Unknown)
    )
    cases.foreach { (raw, expected) =>
      val read = Licence.classify(Licence.Statement.from(raw))
      assertEquals(read.id.map(id => Text.lift.carried(id).text), Some(expected._1))
      assertEquals(read.family, expected._2)
    }
    assertEquals(Licence.classify(Licence.Statement("   ")).id, None)

  test("a statement can be a URL while classify and firstKnown deliberately classify names only"):
    val url = Licence.Url("http://www.creativecommons.org/licenses/by/3.0/de/")
    val read = Licence.ofUrl(url)
    assertEquals(read.family, Licence.Family.CcBy)
    assertEquals(read.id.map(id => Text.lift.carried(id).text), Some("CC-BY-3.0-DE"))
    assertEquals(Licence.ofStatement(Licence.Statement.lift.carried(url)), read)
    assertEquals(Licence.classify(Licence.Statement.lift.carried(url)).family, Licence.Family.Unknown)
    assertEquals(Licence.firstKnown(List(Licence.Statement.lift.carried(url))).family, Licence.Family.Unknown)
    assertEquals(
      Licence.firstKnown(List(Licence.Statement("odd"), Licence.Statement("CC BY 2.0"))).family,
      Licence.Family.CcBy
    )
    assertEquals(Licence.parse(machine = None, short = None).id, None)

  test("URL classification handles public domain, ports and translated deeds"):
    Vector(
      "https://creativecommons.org/publicdomain/zero/1.0/" -> Licence.Family.Cc0,
      "HTTPS://CreativeCommons.org/publicdomain/zero/1.0/deed.de" -> Licence.Family.Cc0,
      "https://creativecommons.org/publicdomain/mark/1.0/" -> Licence.Family.PublicDomain,
      "https://creativecommons.org/licenses/by-nc/4.0/deed.en" -> Licence.Family.CcByNc,
      "https://creativecommons.org/licenses/by-nc-sa/2.0/fr/deed.fr" -> Licence.Family.CcByNcSa,
      "https://creativecommons.org/licenses/by/x/" -> Licence.Family.Unknown,
      "https://rightsstatements.org/vocab/InC/1.0/" -> Licence.Family.Unknown
    ).foreach { (raw, family) =>
      assertEquals(Licence.Url.from(raw).map(Licence.ofUrl).map(_.family), Some(family))
    }

  test("allowlists never admit reserved or unknown rights even if explicitly named"):
    assertEquals(
      Licence.AllowList.families(Licence.AllowList(" CC-BY , gfdl ,all-rights-reserved,unknown,bogus")),
      Set(Licence.Family.CcBy, Licence.Family.Gfdl)
    )
    assertEquals(Licence.AllowList.families(Licence.AllowList(",,,")), Set.empty[Licence.Family])
    assert(!Licence.allowed(Licence.unknown(Licence.Statement("x")), Set(Licence.Family.Unknown)))

  test("only BY variants and GFDL require attribution"):
    assertEquals(Licence.Family.values.toVector.filter(_.needsAttribution).size, 7)
    assertEquals(
      Licence.Family.values.toVector.filter(_.isPublicDomain),
      Vector(Licence.Family.Cc0, Licence.Family.PublicDomain)
    )

  private def spelling(family: Licence.Family): String = Text.lift.carried(Licence.Family.wire(family)).text

  private type Text = Text.T
  private object Text extends Newtype[String, Pure]:
    extension (value: Text) def text: String = unwrap(value)
