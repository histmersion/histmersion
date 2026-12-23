package com.histmersion
package web.kernel.request

import api.kernel.{ApiKey, BuildId, SessionToken}
import api.kernel.creator.Creation
import api.kernel.operation.{Command, Input}

import com.raquo.laminar.api.L.EventStream
import org.scalajs.dom.{
  fetch,
  AbortController,
  AbortSignal,
  Blob,
  BlobPart,
  FormData,
  Headers,
  HttpMethod,
  RequestCredentials,
  RequestInit,
  Response
}

import java.nio.ByteBuffer

import scala.reflect.Typeable
import scala.scalajs.js.{Array as JsArray, Promise}
import scala.scalajs.js.typedarray.Uint8Array

trait Fetcher:
  def send(call: Call): EventStream[Fetcher.Answer]

  def open(key: ApiKey): EventStream[Fetcher.Answer]

object Fetcher:
  enum Answer derives CanEqual:
    case Answered(status: Int, body: String)
    case Unreachable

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

  final private class Browser(build: PageBuild, session: Option[SessionToken]) extends Fetcher:
    def send(call: Call): EventStream[Answer] = exchange(call, proving(call, session) ++ attributed(call))

    def open(key: ApiKey): EventStream[Answer] = exchange(opening, Vector(ApiKey.bearer(key)))

    private def exchange(call: Call, extra: Vector[(String, String)]): EventStream[Answer] =
      val headers = new Headers()
      headers.append("Accept", "application/json, */*;q=0.1")
      extra.foreach((name, value) => headers.append(name, value))
      val init = new RequestInit {}
      init.method = method(call.method)
      init.credentials = RequestCredentials.`same-origin`
      call.body.foreach { text =>
        headers.append("Content-Type", "application/json")
        init.body = text
      }
      call.entity.foreach {
        case Input.Entity.Binary(bytes) =>
          val array = new Uint8Array(bytes.size)
          bytes.zipWithIndex.foreach((byte, index) => array(index) = byte.toShort)
          headers.append("Content-Type", "application/octet-stream")
          init.body = new Blob(JsArray[BlobPart](array.buffer))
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
          init.body = form
      }
      call.upload.foreach { file =>
        headers.append("Content-Type", "application/octet-stream")
        init.body = file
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

  private def method(method: Command.Method): HttpMethod = method match
    case Command.Method.Get    => HttpMethod.GET
    case Command.Method.Post   => HttpMethod.POST
    case Command.Method.Put    => HttpMethod.PUT
    case Command.Method.Patch  => HttpMethod.PATCH
    case Command.Method.Delete => HttpMethod.DELETE

  final private class Scripted(answer: Call -> Answer) extends Fetcher:
    def send(call: Call): EventStream[Answer] = EventStream.fromValue(answer(call))

    def open(key: ApiKey): EventStream[Answer] = EventStream.fromValue(answer(opening))
