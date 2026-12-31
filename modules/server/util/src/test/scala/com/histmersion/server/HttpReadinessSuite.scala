package com.histmersion
package server

import kernel.boundary.text.Show.shown
import util.http.{Client, Http, HttpProblem, Method, Response, Status, Url}
import util.nonempty.NonEmptyVector
import util.storage.Content

import munit.FunSuite

final class HttpReadinessSuite extends FunSuite:
  test("readiness checks the existing health operation on the bound address without authority or a request body"):
    Vector(
      "0.0.0.0" -> "127.0.0.1",
      "127.0.0.1" -> "127.0.0.1",
      "::" -> "[::1]",
      "[::]" -> "[::1]",
      "::1" -> "[::1]",
      "[::1]" -> "[::1]",
      "localhost" -> "localhost"
    ).foreach { (host, authority) =>
      val http = Http.scripted { request =>
        assertEquals(request.url.shown, s"http://$authority:60001/api/health")
        assertEquals(request.method, Method.Get)
        assert(request.headers.isEmpty && request.hidden.isEmpty && request.body.isEmpty)
        Right(Response(Status(200), Vector.empty, Content.utf8("{}")))
      }
      assertEquals(HttpReadiness.checked(host, 60001)(using http), Right(()))
    }

  test("an unexpected response cannot announce a ready listener"):
    Vector(Status(301), Status(404), Status(500)).foreach { status =>
      val http = Http.scripted(_ => Right(Response(status, Vector.empty, Content.utf8(""))))
      assertEquals(
        HttpReadiness.checked("127.0.0.1", 60001)(using http),
        Left(NonEmptyVector.one(HttpReadiness.Problem.Unexpected(status)))
      )
    }

  test("a transport failure retains its structured cause"):
    val problem = HttpProblem.TimedOut(Url("http://127.0.0.1:60001/api/health"), Client.Seconds(1))
    val http = Http.scripted(_ => Left(NonEmptyVector.one(problem)))
    assertEquals(HttpReadiness.checked("127.0.0.1", 60001)(using http), Left(NonEmptyVector.one(problem)))

  test("configured authentication refusal confirms that the security path answers"):
    Vector(Status(401), Status(403)).foreach { status =>
      val http = Http.scripted(_ => Right(Response(status, Vector.empty, Content.utf8(""))))
      assertEquals(HttpReadiness.checked("127.0.0.1", 60001)(using http), Right(()))
    }
