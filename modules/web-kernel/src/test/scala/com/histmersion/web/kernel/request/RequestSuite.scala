package com.histmersion
package web.kernel.request

import api.kernel.ApiKey
import api.kernel.operation.{
  Answer,
  Catalogue,
  Command,
  Exchange,
  Input,
  Operation,
  Output,
  Permission,
  Requires,
  Surfaces
}
import api.kernel.problem.{Error, Outcome, Problem}
import util.nonempty.NonEmptyVector
import web.kernel.entitlement.{Allowed, Entitlements}

import com.raquo.laminar.api.L.{EventBus, Owner}
import munit.FunSuite
import org.scalajs.dom.{Blob, BlobPart}
import sttp.model.{ContentTypeRange, Part}
import sttp.tapir.{
  byteBufferBody,
  multipartBody,
  path,
  query,
  stringBody,
  Codec,
  CodecFormat,
  MultipartCodec,
  RawBodyType,
  RawPart,
  Schema
}

import java.nio.ByteBuffer

import scala.scalajs.js.Array as JsArray

final class RequestSuite extends FunSuite:
  sealed trait Probes[I, O]

  object Probes extends Catalogue[Probes]:
    case object Echo extends Probes[(String, Option[String], String), String] with Requires[Permission.PersonalWrite]
    case object Look extends Probes[Unit, String] with Requires[Permission.InstanceRead]
    case object Receive extends Probes[Unit, String] with Requires[Permission.PersonalWrite]

    def operations: Vector[Catalogue.Declared[Probes, ?, ?]] =
      val echo: Catalogue.Declared[Probes, ?, ?] = declare(Echo)
      val look: Catalogue.Declared[Probes, ?, ?] = declare(Look)
      val receive: Catalogue.Declared[Probes, ?, ?] = declare(Receive)
      Vector(echo, look, receive)

    def operation[I, O](declared: Probes[I, O]): Operation[I, O] = declared match
      case Echo =>
        Operation(
          id = Operation.Id("echo"),
          summary = Operation.Summary("echoes"),
          surfaces = Surfaces.All,
          exchange = Exchange.post(
            Input.triple(
              Input.capture(path[String]("name")).at("api", "echo"),
              Input.query(query[Option[String]]("note")),
              Input.body(stringBody)
            ),
            Output.body(stringBody)
          )
        )
      case Look =>
        Operation(
          id = Operation.Id("look"),
          summary = Operation.Summary("looks"),
          surfaces = Surfaces.All,
          exchange = Exchange.get(Input.empty.at("api", "look"), Output.body(stringBody))
        )
      case Receive =>
        Operation(
          id = Operation.Id("receive"),
          summary = Operation.Summary("receives a streamed body"),
          surfaces = Surfaces.All,
          exchange = Exchange.post(Input.empty.uploaded.at("api", "receive"), Output.body(stringBody))
        )

  private val refusal =
    """{"outcome":"Refused","problems":[{"group":"grant","case":"NotPermitted","text":"not yours"}]}"""

  test("an input becomes its method, path, query and body, each part escaped"):
    val call = Encoding.call(Probes.operation(Probes.Echo), ("a b/ç", Some("x&y"), "body"))
    assertEquals(
      call.map(found => (found.method, found.path, found.body)),
      Some((Command.Method.Post, "/api/echo/a%20b%2F%C3%A7?note=x%26y", Some("body")))
    )
    assertEquals(Encoding.call(Probes.operation(Probes.Echo), ("n", None, "")).map(_.path), Some("/api/echo/n"))

  test("the encoder preserves a binary payload, including zero and signed bytes"):
    val operation = Operation(
      id = Operation.Id("upload"),
      summary = Operation.Summary("binary upload"),
      surfaces = Surfaces.All,
      exchange = Exchange.post(
        Input.oneOfBody(ContentTypeRange.AnyRange -> Input.binary(byteBufferBody)),
        Output.empty
      )
    )
    val buffer = ByteBuffer.allocate(2)
    val _ = buffer.put(0.toByte).put((-1).toByte).flip()
    val encoded = Encoding.call(operation, buffer).flatMap(_.entity).collect { case Input.Entity.Binary(bytes) =>
      bytes
    }
    assertEquals(encoded, Some(Vector(0.toByte, (-1).toByte)))

  test("multipart encoding preserves filenames and refuses an unsupported part instead of losing it"):
    val multipart = MultipartCodec(
      RawBodyType.MultipartBody(Map.empty, Some(RawBodyType.ByteBufferBody)),
      Codec.id[Seq[RawPart], CodecFormat.MultipartFormData](CodecFormat.MultipartFormData(), Schema.binary)
    )
    val operation = Operation(
      id = Operation.Id("multipart"),
      summary = Operation.Summary("multipart upload"),
      surfaces = Surfaces.All,
      exchange = Exchange.post(
        Input.oneOfBody(ContentTypeRange.AnyRange -> Input.multipart(multipartBody(using multipart))),
        Output.empty
      )
    )
    val buffer = ByteBuffer.allocate(2)
    val _ = buffer.put(0.toByte).put((-1).toByte).flip()
    val valid: Seq[RawPart] = Seq(Part("file", buffer).fileName("book.pdf"))
    val encoded = Encoding.call(operation, valid).flatMap(_.entity).collect { case Input.Entity.Multipart(parts) =>
      parts.map(part => (part.name, part.fileName)).toVector
    }
    assertEquals(encoded, Some(Vector("file" -> Some("book.pdf"))))
    assertEquals(Encoding.call(operation, Seq(Part("file", "unsupported"))), None)

  test("a streamed file uses the operation path and requires the operation's permission"):
    given Allowed[Permission.PersonalWrite] = Entitlements
      .of(Vector(Permission.Name("personal.write")))
      .allowed[Permission.PersonalWrite]
      .get
    val calls = Vector.newBuilder[Call]
    val transport = Fetcher.scripted { call => calls += call; Fetcher.Answer.Answered(200, "received") }
    val request = Request.of(Probes, Probes.Receive, transport)
    val owner = new Owner {}
    val seen = Vector.newBuilder[Loaded[String]]
    val watching = request.state.foreach(seen += _)(using owner)
    val blob = new Blob(JsArray[BlobPart]("file bytes"))
    request.upload((), blob)
    watching.kill()
    assertEquals(calls.result().map(_.path), Vector("/api/receive"))
    assert(calls.result().head.upload.exists(_ eq blob))
    assertEquals(seen.result().last, Loaded.Ready("received"))

  test("an upload's share sent shows while it goes and is gone once the server answers"):
    given Allowed[Permission.PersonalWrite] = Entitlements
      .of(Vector(Permission.Name("personal.write")))
      .allowed[Permission.PersonalWrite]
      .get
    val answers = new EventBus[Fetcher.Answer]
    val transport = new Fetcher:
      def send(call: Call) = answers.events.take(1)
      override def sendWatched(call: Call, watch: Fetcher.Share => Unit) =
        watch(Fetcher.Share.of(sent = 50, total = 200))
        answers.events.take(1)
      def open(key: ApiKey) = answers.events.take(1)
    val request = Request.of(Probes, Probes.Receive, transport)
    val owner = new Owner {}
    val shares = Vector.newBuilder[Option[Fetcher.Share]]
    val states = request.state.foreach(_ => ())(using owner)
    val watching = request.sent.foreach(shares += _)(using owner)
    request.upload((), new Blob(JsArray[BlobPart]("file bytes")))
    answers.emit(Fetcher.Answer.Answered(200, "received"))
    watching.kill()
    states.kill()
    assertEquals(shares.result().map(_.map(_.percent)), Vector(None, Some(25L), None))

  test("a transport that cannot watch an upload reports it whole when the server answers"):
    given Allowed[Permission.PersonalWrite] = Entitlements
      .of(Vector(Permission.Name("personal.write")))
      .allowed[Permission.PersonalWrite]
      .get
    val request =
      Request.of(Probes, Probes.Receive, Fetcher.scripted(_ => Fetcher.Answer.Answered(200, "received")))
    val owner = new Owner {}
    val shares = Vector.newBuilder[Option[Fetcher.Share]]
    val states = request.state.foreach(_ => ())(using owner)
    val watching = request.sent.foreach(shares += _)(using owner)
    request.upload((), new Blob(JsArray[BlobPart]("file bytes")))
    watching.kill()
    states.kill()
    assertEquals(shares.result().map(_.map(_.percent)), Vector(None, Some(100L), None))

  test("a share sent stays between nothing and the whole, and is nothing when the total is unknown"):
    assertEquals(Fetcher.Share.of(sent = 300, total = 200).fraction, 1.0)
    assertEquals(Fetcher.Share.of(sent = -5, total = 200).fraction, 0.0)
    assertEquals(Fetcher.Share.of(sent = 5, total = 0).fraction, 0.0)
    assertEquals(Fetcher.Share.of(sent = 1, total = 3).percent, 33L)

  test("a buffered operation refuses an extra streamed file without sending anything"):
    given Allowed[Permission.PersonalWrite] = Entitlements
      .of(Vector(Permission.Name("personal.write")))
      .allowed[Permission.PersonalWrite]
      .get
    val calls = Vector.newBuilder[Call]
    val request =
      Request.of(Probes, Probes.Echo, Fetcher.scripted { call => calls += call; Fetcher.Answer.Unreachable })
    val owner = new Owner {}
    val seen = Vector.newBuilder[Loaded[String]]
    val watching = request.state.foreach(seen += _)(using owner)
    request.upload(("key", None, "text"), new Blob(JsArray[BlobPart]("bytes")))
    watching.kill()
    assertEquals(calls.result(), Vector.empty)
    assertEquals(seen.result().last, Loaded.Garbled)

  test("a success is decoded by the operation's output, a refusal by its error output, anything else is garbled"):
    val look = Probes.operation(Probes.Look)
    assertEquals(Answer.of(look, 200, "seen"), Answer.Answered("seen"))
    assertEquals(
      Answer.of(look, 403, refusal),
      Answer.Refused(
        Error(
          Outcome.Refused,
          NonEmptyVector.one(Problem(Problem.Group("grant"), Problem.Case("NotPermitted"), Problem.Text("not yours")))
        )
      )
    )
    assertEquals(Answer.of(look, 500, "<html>"), Answer.Garbled)

  test("a step after a settled state keeps what it showed while loading or unreachable"):
    assertEquals(Loaded.Loading(None).after(Loaded.Ready("old")), Loaded.Loading(Some("old")))
    assertEquals(Loaded.Unreachable(None).after(Loaded.Loading(Some("old"))), Loaded.Unreachable(Some("old")))
    assertEquals(Loaded.Ready("new").after(Loaded.Ready("old")), Loaded.Ready("new"))
    assertEquals((Loaded.Garbled: Loaded[String]).after(Loaded.Ready("old")).shown, None)

  test("a request needs the permission its operation requires, and only the session grants it"):
    val reader = Entitlements.of(Vector(Permission.Name("instance.read")))
    assert(reader.allowed[Permission.InstanceRead].isDefined)
    assertEquals(reader.allowed[Permission.PersonalWrite], None)
    assertEquals(reader.names, Vector(Permission.Name("instance.read")))
    assert(
      compileErrors("Request.of(Probes, Probes.Echo, Fetcher.scripted(_ => Fetcher.Answer.Unreachable))").nonEmpty
    )

  test("the newest request wins; an unreachable server and a refusal are states"):
    val answers = new EventBus[Fetcher.Answer]
    val transport = new Fetcher:
      def send(call: Call) = answers.events.take(1)
      def open(key: ApiKey) = answers.events.take(1)
    given Allowed[Permission.InstanceRead] =
      Entitlements.of(Vector(Permission.Name("instance.read"))).allowed[Permission.InstanceRead].get
    val request = Request.of(Probes, Probes.Look, transport)
    val owner = new Owner {}
    val seen = Vector.newBuilder[Loaded[String]]
    val watching = request.state.foreach(seen += _)(using owner)
    request.run(())
    answers.emit(Fetcher.Answer.Answered(200, "first"))
    request.run(())
    answers.emit(Fetcher.Answer.Unreachable)
    request.run(())
    answers.emit(Fetcher.Answer.Answered(403, refusal))
    watching.kill()
    assertEquals(
      seen.result().map(_.shown),
      Vector(None, None, Some("first"), Some("first"), Some("first"), Some("first"), None)
    )
