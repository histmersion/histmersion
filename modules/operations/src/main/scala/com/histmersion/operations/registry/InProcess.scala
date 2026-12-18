package com.histmersion
package operations.registry

import sttp.capabilities.Streams
import sttp.model.{HasHeaders, StatusCode}
import sttp.monad.IdentityMonad
import sttp.shared.Identity
import sttp.tapir.{AttributeKey, CodecFormat, RawBodyType, WebSocketBodyOutput}
import sttp.tapir.capabilities.NoStreams
import sttp.tapir.model.ServerRequest
import sttp.tapir.server.ServerEndpoint
import sttp.tapir.server.interceptor.RequestResult
import sttp.tapir.server.interceptor.decodefailure.{DecodeFailureHandler, DecodeFailureInterceptor}
import sttp.tapir.server.interpreter.{BodyListener, RawValue, RequestBody, ServerInterpreter, ToResponseBody}

import java.io.ByteArrayInputStream
import java.nio.ByteBuffer
import java.nio.charset.{Charset, StandardCharsets}

import scala.util.{Success, Try}

final class InProcess(endpoints: Vector[ServerEndpoint[Any, Identity]], decodeFailures: DecodeFailureHandler[Identity]):
  private val interpreter = ServerInterpreter[Any, Identity, String, NoStreams](
    _ => endpoints.toList,
    InProcess.Received,
    InProcess.Answered,
    List(DecodeFailureInterceptor(decodeFailures)),
    _ => ()
  )(using IdentityMonad, InProcess.Listened)

  def answer(request: ServerRequest, body: Option[String]): InProcess.Reply =
    val sent = request.attribute(InProcess.sentKey, InProcess.Sent(body))
    interpreter(sent) match
      case RequestResult.Response(response, _) => InProcess.Reply(response.code, response.body)
      case RequestResult.Failure(_)            => InProcess.Reply(StatusCode.NotFound, None)

object InProcess:
  final case class Reply(status: StatusCode, body: Option[String])

  final private case class Sent(text: Option[String])

  private def sentKey: AttributeKey[Sent] = AttributeKey[Sent]

  private object Received extends RequestBody[Identity, NoStreams]:
    val streams: Streams[NoStreams] = NoStreams

    def toRaw[R](serverRequest: ServerRequest, bodyType: RawBodyType[R], maxBytes: Option[Long]): RawValue[R] =
      val text = serverRequest.attribute(sentKey).flatMap(_.text).fold("")(sent => sent)
      val bytes = text.getBytes(StandardCharsets.UTF_8)
      bodyType match
        case RawBodyType.StringBody(_)   => RawValue(text)
        case RawBodyType.ByteArrayBody   => RawValue(bytes)
        case RawBodyType.ByteBufferBody  => RawValue(ByteBuffer.wrap(bytes))
        case RawBodyType.InputStreamBody => RawValue(ByteArrayInputStream(bytes))
        case _ => throw UnsupportedOperationException("an operation called in process takes JSON or bytes only")

    def toStream(serverRequest: ServerRequest, maxBytes: Option[Long]): streams.BinaryStream =
      throw UnsupportedOperationException("an operation called in process takes no streamed body")

  private object Answered extends ToResponseBody[String, NoStreams]:
    val streams: Streams[NoStreams] = NoStreams

    def fromRawValue[R](v: R, headers: HasHeaders, format: CodecFormat, bodyType: RawBodyType[R]): String =
      bodyType match
        case RawBodyType.StringBody(_)  => v
        case RawBodyType.ByteArrayBody  => String(v, StandardCharsets.UTF_8)
        case RawBodyType.ByteBufferBody => StandardCharsets.UTF_8.decode(v).toString
        case _ => throw UnsupportedOperationException("an operation called in process answers JSON or bytes only")

    def fromStreamValue(
        v: streams.BinaryStream,
        headers: HasHeaders,
        format: CodecFormat,
        charset: Option[Charset]
    ): String = throw UnsupportedOperationException("an operation called in process answers no stream")

    def fromWebSocketPipe[REQ, RESP](
        pipe: streams.Pipe[REQ, RESP],
        o: WebSocketBodyOutput[streams.Pipe[REQ, RESP], REQ, RESP, ?, NoStreams]
    ): String = throw UnsupportedOperationException("an operation called in process answers no web socket")

  private object Listened extends BodyListener[Identity, String]:
    def onComplete(body: String)(cb: Try[Unit] => Unit): String =
      cb(Success(()))
      body
