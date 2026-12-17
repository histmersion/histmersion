package com.histmersion
package web.kernel.request

import api.kernel.SessionToken
import api.kernel.operation.Command

import munit.FunSuite

final class FetcherSuite extends FunSuite:
  private def token: Option[SessionToken] = SessionToken.read("c2Vzc2lvbg")

  test("a change carries the session's token, a read does not"):
    assertEquals(
      Fetcher.proving(Call.to(Command.Method.Post), token),
      Vector("X-Histmersion-Csrf" -> "c2Vzc2lvbg")
    )
    assertEquals(Fetcher.proving(Call.to(Command.Method.Delete), token).length, 1)
    assertEquals(Fetcher.proving(Call.to(Command.Method.Get), token), Vector.empty)

  test("a change from the page is attributed to the person via the web page, a read is not"):
    assertEquals(
      Fetcher.attributed(Call.to(Command.Method.Patch)),
      Vector("X-Histmersion-Creation" -> """{"via":"web"}""")
    )
    assertEquals(Fetcher.attributed(Call.to(Command.Method.Get)), Vector.empty)

  test("a page that was given no session sends no token"):
    assertEquals(Fetcher.proving(Call.to(Command.Method.Post), None), Vector.empty)

  test("a token is read only as the server writes it"):
    assertEquals(SessionToken.read(""), None)
    assertEquals(SessionToken.read("a token"), None)
    assertEquals(SessionToken.read("x" * 129), None)
    assert(SessionToken.read("Ab-_09").isDefined)
