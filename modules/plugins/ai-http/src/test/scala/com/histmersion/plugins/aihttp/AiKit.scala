package com.histmersion
package plugins.aihttp

import domain.kernel.problem.Problems
import plugin.api.{Plugin, Settings}
import plugin.testkit.{HttpMode, PluginHarness}
import util.http.Client
import util.plugins.CopyLimit

import com.sun.net.httpserver.HttpServer

import java.net.{InetAddress, InetSocketAddress}
import java.time.{Clock, Duration, Instant, ZoneOffset}
import java.util.concurrent.atomic.AtomicReference

import scala.io.Source
import scala.jdk.CollectionConverters.*

final class AiKit(loader: ClassLoader):
  def run[A](plugin: String, host: String, mode: HttpMode = HttpMode.offline, block: String = "")(
      use: PluginHarness => A
  ): Either[Problems, A] =
    PluginHarness.run(
      Plugin.Info.Id.of(plugin),
      PluginHarness.Block.lift.carried(Settings.Text.of(block)),
      mode,
      PluginHarness.Site(
        Map.empty,
        Clock.fixed(Instant.parse("2026-12-19T06:00:00Z"), ZoneOffset.UTC),
        Duration.ofSeconds(30),
        loader,
        PluginHarness.Host.of(host),
        CopyLimit(1048576L)
      )
    )(use)

  def live: HttpMode = HttpMode.Live(
    Client(
      Client.Agent("histmersion-test"),
      Client.Seconds(5L),
      Client.Seconds(5L),
      Client.Streaming(Client.ChunkBytes(65536), Client.HeadBytes(65536L))
    )
  )

  def text(name: String): String = resource(s"aihttp/$name")

  def resource(path: String): String =
    val source = Source.fromResource(path, loader)
    try source.mkString
    finally source.close()

object AiKit:
  def providers(port: Int, keyed: Boolean, extra: String): String =
    val key = if keyed then "\"k-test\"" else "\"\""
    s"""histmersion.agents.providers {
       |  anthropic { base-url = "http://127.0.0.1:$port/anthropic", api-key = $key, strict-tools = false, timeout-seconds = 5 }
       |  openai { base-url = "http://127.0.0.1:$port/openai/v1", api-key = $key, strict-tools = true, timeout-seconds = 5 }
       |  local { base-url = "http://127.0.0.1:$port/local/v1", api-key = "", strict-tools = false, timeout-seconds = 5 }
       |}
       |$extra""".stripMargin

  final case class Seen(method: String, path: String, headers: Vector[(String, String)], body: String)

  final case class Answer(status: Int, body: String)

  final class Upstream private (server: HttpServer, seen: AtomicReference[Vector[Seen]]):
    def port: Int = server.getAddress.getPort
    def requests: Vector[Seen] = seen.get()
    def stop(): Unit = server.stop(0)

  object Upstream:
    def start(answer: Answer): Upstream =
      val seen = AtomicReference(Vector.empty[Seen])
      val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress, 0), 0)
      server.createContext(
        "/",
        exchange =>
          val headers = exchange.getRequestHeaders.asScala.toVector
            .map((name, values) => name -> values.asScala.mkString(","))
            .sortBy(_._1)
          val body = String(exchange.getRequestBody.readAllBytes(), "UTF-8")
          val _ = seen.updateAndGet(
            _ :+ Seen(
              method = exchange.getRequestMethod,
              path = exchange.getRequestURI.getRawPath,
              headers = headers,
              body = body
            )
          )
          val reply = answer.body.getBytes("UTF-8")
          exchange.getResponseHeaders.add("Content-Type", "application/json")
          exchange.sendResponseHeaders(answer.status, reply.length.toLong)
          exchange.getResponseBody.write(reply)
          exchange.close()
      )
      server.start()
      Upstream(server, seen)
