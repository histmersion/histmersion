package com.histmersion
package util.http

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

  test("a redirect's location resolves against the URL it answered, to an http or https URL only"):
    val from = Url("https://api.example.org/works/1?q=1")
    assertEquals(
      from.resolved(Header.Value("https://dn1.eu.example.org/0/x.pdf")),
      Some(Url("https://dn1.eu.example.org/0/x.pdf"))
    )
    assertEquals(from.resolved(Header.Value("/download/x.pdf")), Some(Url("https://api.example.org/download/x.pdf")))
    assertEquals(from.resolved(Header.Value("2")), Some(Url("https://api.example.org/works/2")))
    assertEquals(from.resolved(Header.Value("file:///etc/passwd")), None)
    assertEquals(from.resolved(Header.Value("ftp://example.org/x")), None)
    assertEquals(from.resolved(Header.Value("https://exa mple.org/")), None)

  test("an origin is the scheme, host and port: a change of any of them is another origin"):
    val origin = Url("https://API.example.org/works/1").origin
    assert(origin.isDefined)
    assertEquals(Url("https://api.example.org:443/other").origin, origin)
    assertNotEquals(Url("http://api.example.org/works/1").origin, origin)
    assertNotEquals(Url("https://api.example.org:8443/works/1").origin, origin)
    assertNotEquals(Url("https://cdn.example.org/works/1").origin, origin)
    assertEquals(Url("http://example.org/").origin, Url("http://example.org:80/x").origin)
    assertEquals(Url("mailto:someone@example.org").origin, None)

  test("a header name is lowered"):
    assertEquals(Header.Name("Retry-After").lowered, Header.Name("retry-after"))
