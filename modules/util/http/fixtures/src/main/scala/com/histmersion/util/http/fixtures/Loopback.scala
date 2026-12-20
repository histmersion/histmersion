package com.histmersion
package util.http.fixtures

import util.http.Url

import com.sun.net.httpserver.{HttpHandler, HttpServer}

import java.net.{InetAddress, InetSocketAddress, URI}

final class Loopback private (server: HttpServer):
  def port: Int = server.getAddress.getPort

  def url(host: String, path: String): Url = Url.of(URI("http", null, host, port, path, null, null).toString)

  def stop(): Unit = server.stop(0)

object Loopback:
  final case class Route(path: String, handler: HttpHandler)

  def start(routes: Route*): Loopback =
    val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress, 0), 0)
    routes.foreach(route => server.createContext(route.path, route.handler))
    server.start()
    Loopback(server)

  def served[A](routes: Route*)(use: Loopback => A): A =
    val loopback = start(routes*)
    try use(loopback)
    finally loopback.stop()
