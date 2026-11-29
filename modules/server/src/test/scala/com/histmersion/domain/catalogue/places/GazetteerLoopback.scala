package com.histmersion
package domain.catalogue.places

import com.sun.net.httpserver.{HttpExchange, HttpServer}

import java.io.ByteArrayOutputStream
import java.net.{InetSocketAddress, URI}
import java.util.zip.{ZipEntry, ZipOutputStream}
import scala.jdk.CollectionConverters.*

final class GazetteerLoopback:
  private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
  @volatile private var answer: (Int, Array[Byte]) = (404, Array.emptyByteArray)
  private val seen = java.util.concurrent.ConcurrentLinkedQueue[GazetteerLoopback.Request]()

  server.createContext(
    "/",
    (ex: HttpExchange) =>
      val headers = ex.getRequestHeaders.asScala.toList.map((k, vs) => k -> vs.asScala.mkString(", "))
      seen.add(GazetteerLoopback.Request(ex.getRequestMethod, ex.getRequestURI.toString, headers))
      val (status, body) = answer
      ex.sendResponseHeaders(status, if body.isEmpty then -1 else body.length.toLong)
      if body.nonEmpty then ex.getResponseBody.write(body)
      ex.close()
  )
  server.start()

  val origin: String = s"http://127.0.0.1:${server.getAddress.getPort}"

  def local(url: String): String =
    val u = URI.create(url)
    origin + u.getRawPath + Option(u.getRawQuery).fold("")("?" + _)

  def answerWith(status: Int, body: Array[Byte]): Unit = answer = (status, body)

  def take(): List[GazetteerLoopback.Request] =
    Iterator.continually(seen.poll()).takeWhile(_ != null).toList

  def stop(): Unit = server.stop(0)

object GazetteerLoopback:
  final case class Request(method: String, target: String, headers: List[(String, String)])

  def zip(entries: List[(String, Array[Byte])]): Array[Byte] =
    val out = ByteArrayOutputStream()
    val z = ZipOutputStream(out)
    entries.foreach { (name, bytes) =>
      z.putNextEntry(ZipEntry(name))
      if !name.endsWith("/") then z.write(bytes)
      z.closeEntry()
    }
    z.close()
    out.toByteArray
