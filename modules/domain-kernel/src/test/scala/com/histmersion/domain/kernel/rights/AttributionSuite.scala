package com.histmersion
package domain.kernel.rights

import munit.FunSuite

final class AttributionSuite extends FunSuite:
  test("a known statement wins over its URL and all attribution text is trimmed"):
    val credit = Attribution.Credit.from(" Zq, CC BY-SA ").toOption.get
    val author = Attribution.Author.from(" Zq Photographer ")
    val url = Licence.Url("https://creativecommons.org/publicdomain/zero/1.0/")
    val read = Attribution.stated(Licence.Statement("CC BY-SA 4.0"), Some(url), author, credit)
    assertEquals(read.licence.family, Licence.Family.CcBySa)
    assertEquals(read.author, Some(Attribution.Author("Zq Photographer")))
    assertEquals(read.credit, Attribution.Credit("Zq, CC BY-SA"))
    assertEquals(read.licenceUrl, Some(url))

  test("a recognized URL rescues an unknown statement but cannot override a refusal"):
    val credit = Attribution.Credit("Zq")
    val url = Some(Licence.Url("https://creativecommons.org/licenses/by/3.0/"))
    assertEquals(
      Attribution.stated(Licence.Statement("see the licence"), url, None, credit).licence.family,
      Licence.Family.CcBy
    )
    assertEquals(
      Attribution.stated(Licence.Statement("All rights reserved"), url, None, credit).licence.family,
      Licence.Family.AllRightsReserved
    )
    assertEquals(
      Attribution
        .stated(Licence.Statement("see the licence"), Some(Licence.Url("https://zq.example/terms")), None, credit)
        .licence
        .family,
      Licence.Family.Unknown
    )

  test("blank credit is refused and blank optional text becomes absent"):
    assertEquals(Attribution.Credit.from(" \n "), Left(Attribution.Problem.CreditRequired))
    assertEquals(Attribution.Author.from(" "), None)
    assertEquals(Licence.Url.from(" "), None)

  test("host statements retain their supplied canonical document and author"):
    val url = Licence.Url("https://creativecommons.org/publicdomain/zero/1.0/")
    val read = Attribution.cc0(Some(Attribution.Author("Zq")), Attribution.Credit("Zq, CC0"), url)
    assertEquals(read.licence.family, Licence.Family.Cc0)
    assertEquals(read.licenceUrl, Some(url))
    assertEquals(Attribution.publicDomain(None, Attribution.Credit("Zq Museum"), None).licenceUrl, None)
