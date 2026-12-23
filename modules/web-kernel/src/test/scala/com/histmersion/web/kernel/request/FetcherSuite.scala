package com.histmersion
package web.kernel.request

import api.kernel.SessionToken
import api.kernel.operation.Command

import com.raquo.laminar.api.L.{EventBus, Owner}
import munit.FunSuite
import org.scalajs.dom.{AbortSignal, Event, EventTarget}

final class FetcherSuite extends FunSuite:
  private def token: Option[SessionToken] = SessionToken.read("c2Vzc2lvbg")

  test("a superseded exchange is aborted, the newest one only when nothing listens any more"):
    val signals = Vector.newBuilder[AbortSignal]
    val asked = new EventBus[Unit]
    given Owner = new Owner {}
    val watching =
      asked.events.flatMapSwitch(_ => Fetcher.cancellable((signal, _) => signals += signal)).foreach(_ => ())
    asked.emit(())
    asked.emit(())
    assertEquals(signals.result().map(_.aborted), Vector(true, false))
    watching.kill()
    assert(signals.result().last.aborted)

  test("an answer is passed on while someone listens, and dropped once the exchange was aborted"):
    val arrival = new EventTarget()
    val seen = Vector.newBuilder[Fetcher.Answer]
    given Owner = new Owner {}
    val asked = new EventBus[Unit]
    val watching = asked.events
      .flatMapSwitch(_ =>
        Fetcher.cancellable((_, answer) =>
          arrival.addEventListener("answer", (_: Event) => answer(Fetcher.Answer.Answered(200, "ok")))
        )
      )
      .foreach(seen += _)
    asked.emit(())
    asked.emit(())
    val _ = arrival.dispatchEvent(new Event("answer"))
    watching.kill()
    val _ = arrival.dispatchEvent(new Event("answer"))
    assertEquals(seen.result(), Vector(Fetcher.Answer.Answered(200, "ok")))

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
