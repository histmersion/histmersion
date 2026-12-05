package com.histmersion.util.http

import munit.FunSuite

final class UrlSuite extends FunSuite:
  test("a URL's host is read in lower case; a URL without one, or malformed, has none"):
    assertEquals(Url("https://API.Example.org/works?q=1").host, Some(Url.Host("api.example.org")))
    assertEquals(Url("mailto:someone@example.org").host, None)
    assertEquals(Url("https://exa mple.org/").host, None)

  test("a host is within a grant naming it, or a wildcard over its parent domain"):
    val host = Url.Host("api.example.org")
    assertEquals(host.within(Url.Host("api.example.org")), Url.Coverage.Within)
    assertEquals(host.within(Url.Host("API.example.org")), Url.Coverage.Within)
    assertEquals(host.within(Url.Host("*.example.org")), Url.Coverage.Within)
    assertEquals(host.within(Url.Host("example.org")), Url.Coverage.Outside)
    assertEquals(Url.Host("evilexample.org").within(Url.Host("*.example.org")), Url.Coverage.Outside)

  test("a header name is lowered"):
    assertEquals(Header.Name("Retry-After").lowered, Header.Name("retry-after"))
