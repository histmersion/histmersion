package com.histmersion
package util.http.fixtures

import util.http.Status

import com.sun.net.httpserver.HttpExchange
import munit.FunSuite

import java.io.IOException
import java.util.concurrent.{CountDownLatch, TimeUnit}
import java.util.concurrent.atomic.AtomicLong

import scala.concurrent.duration.DurationInt

final class EndlessUploadSuite extends FunSuite:
  private val chunkBytes = 8192

  private def plan(ceiling: Long) =
    EndlessUpload.Plan("/upload", Vector("X-Probe" -> "endless"), chunkBytes, ceiling, 2.seconds)

  private def readUpTo(limit: Long, read: AtomicLong)(exchange: HttpExchange): Unit =
    val body = exchange.getRequestBody
    try
      Iterator
        .continually(body.readNBytes(4096).length)
        .takeWhile(_ > 0)
        .takeWhile(count => read.addAndGet(count.toLong) < limit)
        .foreach(identity)
    catch case _: IOException => ()

  test("a server that refuses after a limit ends the upload: answered with its status or closed, never unstopped"):
    val read = AtomicLong(0L)
    val refusing = Loopback.Route(
      "/upload",
      exchange =>
        readUpTo(65536L, read)(exchange)
        exchange.sendResponseHeaders(413, -1L)
        exchange.close()
    )
    val upload = Loopback.served(refusing)(server => EndlessUpload.to(server.port, plan(1L << 34)))
    assert(
      upload.ending == EndlessUpload.Ending.Answered(Status(413)) || upload.ending == EndlessUpload.Ending.PeerClosed,
      upload.toString
    )
    assert(upload.sent >= 65536L - chunkBytes, upload.toString)
    assert(upload.sent < (1L << 34), upload.toString)

  test(
    "a server that reads everything is sent the ceiling, whole chunks counted, and the upload says it was never stopped"
  ):
    val read = AtomicLong(0L)
    val reading = Loopback.Route("/upload", exchange => readUpTo(Long.MaxValue, read)(exchange))
    val ceiling = 64L * chunkBytes
    val upload = Loopback.served(reading)(server => EndlessUpload.to(server.port, plan(ceiling)))
    assertEquals(upload, EndlessUpload(ceiling, EndlessUpload.Ending.Unstopped))

  test("a server that stops reading without closing leaves the upload stalled, after what its buffers took"):
    val released = CountDownLatch(1)
    val holding = Loopback.Route(
      "/upload",
      exchange =>
        val _ = released.await(30L, TimeUnit.SECONDS)
        exchange.close()
    )
    val upload = Loopback.served(holding) { server =>
      try EndlessUpload.to(server.port, plan(1L << 34))
      finally released.countDown()
    }
    assertEquals(upload.ending, EndlessUpload.Ending.Stalled)
    assertEquals(upload.sent % chunkBytes, 0L)
    assert(upload.sent < 1048576L, upload.toString)

  test("the bytes reported sent are whole chunks, never more than the server could have been offered"):
    val read = AtomicLong(0L)
    val reading = Loopback.Route("/upload", exchange => readUpTo(Long.MaxValue, read)(exchange))
    val ceilings = List(1L, chunkBytes.toLong, 3L * chunkBytes + 1L)
    val sent =
      ceilings.map(ceiling => Loopback.served(reading)(server => EndlessUpload.to(server.port, plan(ceiling)).sent))
    assertEquals(sent, List(chunkBytes.toLong, chunkBytes.toLong, 4L * chunkBytes))
