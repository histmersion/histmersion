package com.histmersion
package server

import util.json.RawJson
import util.json.RawJson.noSpaces

import hearth.kindlings.jsoniterjson.Json

import java.io.ByteArrayOutputStream
import java.net.http.{HttpClient, HttpRequest, HttpResponse}
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import java.util.concurrent.{CompletableFuture, Flow, TimeUnit}

import scala.collection.concurrent.TrieMap
object M8Capture:
  final private case class Site(suite: String, url: String, root: Path)

  private val sites = TrieMap.empty[Int, Site]
  private val history = TrieMap.empty[(String, String), Site]
  private val label = ThreadLocal.withInitial(() => "")
  private val input = Files.createTempDirectory("histmersion-m8-capture-input")

  private def text(value: String): Json = Json.fromString(value)

  private def invoke(action: String, record: Json): String =
    val metadata = Files.createTempFile(input, "metadata-", ".json")
    val output = Files.createTempFile(input, "result-", ".json")
    val _ = Files.writeString(metadata, record.noSpaces, UTF_8)
    val process = new ProcessBuilder(
      "python3",
      sys.env("HISTMERSION_M8_CAPTURE"),
      action,
      "--metadata",
      metadata.toString,
      "--output",
      sys.env("HISTMERSION_M8_CAPTURE_DIR")
    ).redirectOutput(output.toFile).redirectError(ProcessBuilder.Redirect.INHERIT).start()
    if process.waitFor() != 0 then throw IllegalStateException(s"M8 capture failed: $action")
    Files.readString(output, UTF_8)

  private def bodyFile(bytes: Array[Byte]): Path =
    val path = Files.createTempFile(input, "body-", ".bin")
    val _ = Files.write(path, bytes)
    path

  def serving(port: Int, suite: String, url: String, root: Path): Unit =
    val site = Site(suite, url, root)
    sites.put(port, site)
    history.put((suite, url), site)
    ()

  def stopped(port: Int): Unit =
    sites.remove(port)
    ()

  def step[A](name: String)(run: => A): A =
    val previous = label.get()
    label.set(name)
    try run
    finally label.set(previous)

  private def requestBody(request: HttpRequest): Array[Byte] =
    if request.bodyPublisher().isEmpty then Array.emptyByteArray
    else
      val result = CompletableFuture[Array[Byte]]()
      val bytes = ByteArrayOutputStream()
      request
        .bodyPublisher()
        .get()
        .subscribe(new Flow.Subscriber[ByteBuffer]:
          def onSubscribe(subscription: Flow.Subscription): Unit = subscription.request(Long.MaxValue)
          def onNext(buffer: ByteBuffer): Unit =
            val part = new Array[Byte](buffer.remaining())
            buffer.get(part)
            bytes.write(part)
          def onError(error: Throwable): Unit =
            result.completeExceptionally(error)
            ()
          def onComplete(): Unit =
            result.complete(bytes.toByteArray)
            ())
      result.get(10, TimeUnit.SECONDS)

  private def checkpoint(site: Site, method: String, path: String, headers: String, bytes: Array[Byte]): String =
    invoke(
      "checkpoint",
      Json.obj(
        "suite" -> text(site.suite),
        "url" -> text(site.url),
        "root" -> text(site.root.toString),
        "method" -> text(method),
        "path" -> text(path),
        "step" -> text(label.get()),
        "headers" -> text(headers),
        "body" -> text(bodyFile(bytes).toString)
      )
    )

  def send[A <: Matchable](
      http: HttpClient,
      request: HttpRequest,
      handler: HttpResponse.BodyHandler[A]
  ): HttpResponse[A] =
    val site = sites.getOrElse(request.uri().getPort, throw IllegalStateException("unknown M8 capture server"))
    val before = checkpoint(
      site,
      request.method(),
      request.uri().getRawPath + Option(request.uri().getRawQuery).fold("")("?" + _),
      request.headers().map().toString,
      requestBody(request)
    )
    val result = http.send(request, handler)
    val bytes = result.body() match
      case value: String      => value.getBytes(UTF_8)
      case value: Array[Byte] => value
      case _                  => throw IllegalStateException("unsupported M8 response body")
    val _ = invoke(
      "response",
      Json.obj(
        "request" -> RawJson
          .parse(before)
          .fold(error => throw IllegalStateException(error.toString), identity),
        "status" -> Json.fromInt(result.statusCode()),
        "headers" -> text(result.headers().map().toString),
        "body" -> text(bodyFile(bytes).toString)
      )
    )
    result

  private def project(suite: String, name: String, kind: String, bytes: Array[Byte]): Unit =
    val _ = invoke(
      "projection",
      Json.obj(
        "suite" -> text(suite),
        "name" -> text(name),
        "kind" -> text(kind),
        "body" -> text(bodyFile(bytes).toString)
      )
    )

  def identities(suite: String, names: Map[String, String]): Map[String, String] =
    project(
      suite,
      "identities",
      "identities",
      names.toVector.sorted.map((uid, name) => s"$uid\t$name").mkString("", "\n", "\n").getBytes(UTF_8)
    )
    names

  def answer(suite: String, name: String, actual: String): Unit =
    project(suite, name, "answer", actual.getBytes(UTF_8))

  def finished(suite: String): Unit =
    history.values.filter(_.suite == suite).toVector.sortBy(_.url).foreach { site =>
      val _ = checkpoint(site, "FINAL", "", "", Array.emptyByteArray)
    }
