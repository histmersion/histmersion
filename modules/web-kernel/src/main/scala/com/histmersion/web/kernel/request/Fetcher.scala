package com.histmersion
package web.kernel.request

import api.kernel.{ApiKey, BuildId, SessionToken}
import api.kernel.creator.Creation
import api.kernel.operation.{Command, Input}
import kernel.Newtype

import com.raquo.laminar.api.L.EventStream
import io.github.iltotore.iron.constraint.any.Pure
import org.scalajs.dom.{
  fetch,
  AbortController,
  AbortSignal,
  Blob,
  BlobPart,
  Event,
  FormData,
  Headers,
  HttpMethod,
  ProgressEvent,
  RequestCredentials,
  RequestInit,
  Response,
  XMLHttpRequest
}

import java.nio.ByteBuffer

import scala.math.{max, min, round}
import scala.reflect.Typeable
import scala.scalajs.js.{Array as JsArray, Promise}
import scala.scalajs.js.typedarray.Uint8Array

trait Fetcher:
  def send(call: Call): EventStream[Fetcher.Answer]

  def sendWatched(call: Call, watch: Fetcher.Share => Unit): EventStream[Fetcher.Answer] =
    send(call).tapEach(_ => watch(Fetcher.Share.whole))

  def open(key: ApiKey): EventStream[Fetcher.Answer]

object Fetcher:
  enum Answer derives CanEqual:
    case Answered(status: Int, body: String)
    case Unreachable

  type Share = Share.T
  object Share extends Newtype[Double, Pure]:
    val whole: Share = carry(1.0)

    def of(sent: Double, total: Double): Share =
      carry(if total <= 0 || !sent.isFinite || !total.isFinite then 0.0 else max(0.0, min(1.0, sent / total)))

    extension (share: Share)
      def fraction: Double = unwrap(share)
      def percent: Long = round(unwrap(share) * 100)

  def browser(build: PageBuild, session: Option[SessionToken]): Fetcher = Browser(build, session)

  def scripted(answer: Call -> Answer): Fetcher = Scripted(answer)

  def proving(call: Call, session: Option[SessionToken]): Vector[(String, String)] =
    if call.method == Command.Method.Get then Vector.empty
    else session.toVector.map(token => SessionToken.header -> SessionToken.written(token))

  def attributed(call: Call): Vector[(String, String)] =
    if call.method == Command.Method.Get then Vector.empty
    else Vector(Creation.Requested.header -> Creation.Requested(createdBy = None, via = Some(Creation.Via.Web)).written)

  def opening: Call = Call.to(Command.Method.Post).segment(ApiKey.opening)

  def cancellable(begin: (AbortSignal, Answer => Unit) => Unit): EventStream[Answer] =
    val controller = new AbortController()
    EventStream.fromCustomSource[Answer](
      shouldStart = _ == 1,
      start = (fire, _, _, started) =>
        begin(controller.signal, answer => if started() && !controller.signal.aborted then fire(answer)),
      stop = _ => controller.abort()
    )

  private enum Payload:
    case Text(text: String)
    case Data(blob: Blob)
    case Form(form: FormData)

  final private case class Prepared(headers: Vector[(String, String)], body: Option[Payload])

  final private class Browser(build: PageBuild, session: Option[SessionToken]) extends Fetcher:
    def send(call: Call): EventStream[Answer] = exchange(call, proving(call, session) ++ attributed(call))

    override def sendWatched(call: Call, watch: Share => Unit): EventStream[Answer] =
      if call.entity.isEmpty && call.upload.isEmpty then send(call)
      else watched(call, prepared(call, proving(call, session) ++ attributed(call)), watch)

    def open(key: ApiKey): EventStream[Answer] = exchange(opening, Vector(ApiKey.bearer(key)))

    private def prepared(call: Call, extra: Vector[(String, String)]): Prepared =
      val octets = "Content-Type" -> "application/octet-stream"
      val text = call.body.map(body => Prepared(Vector("Content-Type" -> "application/json"), Some(Payload.Text(body))))
      val entity = call.entity.map {
        case Input.Entity.Binary(bytes) =>
          val array = new Uint8Array(bytes.size)
          bytes.zipWithIndex.foreach((byte, index) => array(index) = byte.toShort)
          Prepared(Vector(octets), Some(Payload.Data(new Blob(JsArray[BlobPart](array.buffer)))))
        case Input.Entity.Multipart(parts) =>
          val form = new FormData()
          parts.foreach { part =>
            summon[Typeable[ByteBuffer]].unapply(part.body).foreach { buffer =>
              val array = new Uint8Array(buffer.remaining())
              (0 until buffer.remaining())
                .foreach(index => array(index) = buffer.get(buffer.position() + index).toShort)
              val blob = new Blob(JsArray[BlobPart](array.buffer))
              part.fileName match
                case Some(name) => form.append(part.name, blob, name)
                case None       => form.append(part.name, blob)
            }
          }
          Prepared(Vector.empty, Some(Payload.Form(form)))
      }
      val upload = call.upload.map(file => Prepared(Vector(octets), Some(Payload.Data(file))))
      val layers = Vector(text, entity, upload).flatten
      Prepared(
        (("Accept", "application/json, */*;q=0.1") +: extra) ++ layers.flatMap(_.headers),
        layers.flatMap(_.body).lastOption
      )

    private def exchange(call: Call, extra: Vector[(String, String)]): EventStream[Answer] =
      val request = prepared(call, extra)
      val headers = new Headers()
      request.headers.foreach((name, value) => headers.append(name, value))
      val init = new RequestInit {}
      init.method = method(call.method)
      init.credentials = RequestCredentials.`same-origin`
      request.body.foreach {
        case Payload.Text(text) => init.body = text
        case Payload.Data(blob) => init.body = blob
        case Payload.Form(form) => init.body = form
      }
      init.headers = headers
      cancellable { (signal, answer) =>
        init.signal = signal
        val answered: Promise[Answer] = fetch(call.path, init).`then`[Answer] { (response: Response) =>
          build.answered(Option(response.headers.get(BuildId.header)).flatMap(BuildId.read))
          response.text().`then`[Answer]((text: String) => Answer.Answered(response.status, text))
        }
        val _ = answered.`then`[Unit](found => answer(found)).`catch`[Unit](_ => answer(Answer.Unreachable))
      }

    private def watched(call: Call, request: Prepared, watch: Share => Unit): EventStream[Answer] =
      cancellable { (signal, answer) =>
        val exchange = new XMLHttpRequest()
        exchange.open(Command.sent(call.method).method, call.path)
        request.headers.foreach((name, value) => exchange.setRequestHeader(name, value))
        exchange.upload.addEventListener(
          "progress",
          (event: ProgressEvent) =>
            if event.lengthComputable then watch(Share.of(sent = event.loaded, total = event.total))
        )
        exchange.addEventListener(
          "load",
          (_: Event) =>
            build.answered(Option(exchange.getResponseHeader(BuildId.header)).flatMap(BuildId.read))
            answer(Answer.Answered(exchange.status, exchange.responseText))
        )
        exchange.addEventListener("error", (_: Event) => answer(Answer.Unreachable))
        signal.addEventListener("abort", (_: Event) => exchange.abort())
        request.body match
          case Some(Payload.Text(text)) => exchange.send(text)
          case Some(Payload.Data(blob)) => exchange.send(blob)
          case Some(Payload.Form(form)) => exchange.send(form)
          case None                     => exchange.send()
      }

  private def method(method: Command.Method): HttpMethod = method match
    case Command.Method.Get    => HttpMethod.GET
    case Command.Method.Post   => HttpMethod.POST
    case Command.Method.Put    => HttpMethod.PUT
    case Command.Method.Patch  => HttpMethod.PATCH
    case Command.Method.Delete => HttpMethod.DELETE

  final private class Scripted(answer: Call -> Answer) extends Fetcher:
    def send(call: Call): EventStream[Answer] = EventStream.fromValue(answer(call))

    def open(key: ApiKey): EventStream[Answer] = EventStream.fromValue(answer(opening))
