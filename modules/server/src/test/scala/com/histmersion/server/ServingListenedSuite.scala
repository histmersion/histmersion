package com.histmersion
package server

import munit.FunSuite

import scala.collection.mutable.ArrayBuffer

final class ServingListenedSuite extends FunSuite:
  final private case class Bound(host: String, port: Int)

  private def started(hosts: List[String], port: Int, drawn: Int): (Serving.Listened[Bound], Vector[(String, Int)]) =
    val asked = ArrayBuffer.empty[(String, Int)]
    val listened = Serving.listened(hosts, port) { (host, chosen) =>
      asked += host -> chosen
      Bound(host, if chosen == 0 then drawn else chosen)
    }(_.port)
    (listened, asked.toVector)

  test("every listed address gets a listener, the others on the port the first one was given"):
    val (listened, asked) = started(List("127.0.0.1", "100.64.0.1", "fd7a:115c:a1e0::1"), 0, 61896)
    assertEquals(asked, Vector("127.0.0.1" -> 0, "100.64.0.1" -> 61896, "fd7a:115c:a1e0::1" -> 61896))
    assertEquals(listened.port, 61896)
    assertEquals(listened.bindings.map(_.host), List("127.0.0.1", "100.64.0.1", "fd7a:115c:a1e0::1"))

  test("a fixed port is used for every address, and no address listed listens on loopback"):
    val (fixed, asked) = started(List("127.0.0.1", "100.64.0.1"), 8000, 1)
    assertEquals(asked, Vector("127.0.0.1" -> 8000, "100.64.0.1" -> 8000))
    assertEquals(fixed.port, 8000)
    val (none, loopback) = started(Nil, 8000, 1)
    assertEquals(loopback, Vector("127.0.0.1" -> 8000))
    assertEquals(none.bindings, List(Bound("127.0.0.1", 8000)))
