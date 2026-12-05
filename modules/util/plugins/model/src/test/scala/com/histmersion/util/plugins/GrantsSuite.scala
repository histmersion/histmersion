package com.histmersion.util.plugins

import com.histmersion.util.http.Url
import munit.FunSuite

final class GrantsSuite extends FunSuite:
  test("a URL is reached when its host is granted; no grant, or no host, reaches nothing"):
    val grants = Grants(Vector(Url.Host("api.zq.example"), Url.Host("*.mirror.zq.example")))
    assertEquals(grants.reaches(Url("https://api.zq.example/works")), Url.Coverage.Within)
    assertEquals(grants.reaches(Url("https://eu.mirror.zq.example/a")), Url.Coverage.Within)
    assertEquals(grants.reaches(Url("https://zq.example/")), Url.Coverage.Outside)
    assertEquals(grants.reaches(Url("relative/path")), Url.Coverage.Outside)
    assertEquals(Grants.none.reaches(Url("https://api.zq.example/")), Url.Coverage.Outside)
