package com.histmersion
package server

import kernel.Newtype
import operations.registry.Registry

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import io.github.iltotore.iron.constraint.any.Pure
import io.netty.buffer.Unpooled
import io.netty.channel.{ChannelDuplexHandler, ChannelFutureListener, ChannelHandler, ChannelHandlerContext}
import io.netty.channel.{ChannelPipeline, ChannelPromise}
import io.netty.handler.codec.http.{
  DefaultFullHttpResponse,
  HttpContent,
  HttpHeaderNames,
  HttpHeaderValues,
  HttpRequest,
  HttpResponse,
  HttpResponseStatus,
  HttpServerCodec,
  HttpStatusClass,
  HttpUtil,
  HttpVersion,
  LastHttpContent,
  QueryStringDecoder
}
import io.netty.util.ReferenceCountUtil
import scribe.Logger
import sttp.shared.Identity
import sttp.tapir.AnyEndpoint
import sttp.tapir.server.ServerEndpoint
import sttp.tapir.server.netty.NettyConfig

import java.nio.charset.StandardCharsets.UTF_8
import java.util.concurrent.atomic.AtomicReference

import scala.annotation.tailrec

final class BodyCap(routes: Vector[BodyCap.Route]) extends ChannelDuplexHandler:
  private val reading = AtomicReference[BodyCap.Reading](BodyCap.Reading.Passing)

  override def channelRead(context: ChannelHandlerContext, message: Object): Unit = message match
    case request: HttpRequest => opened(context, request)
    case content: HttpContent => continued(context, content)
    case other                => val _ = context.fireChannelRead(other)

  override def write(context: ChannelHandlerContext, message: Object, promise: ChannelPromise): Unit =
    message match
      case response: HttpResponse if !HttpStatusClass.INFORMATIONAL.contains(response.status.code) =>
        val _ = reading.updateAndGet(_.responded)
      case _ => ()
    val _ = context.write(message, promise)

  private def opened(context: ChannelHandlerContext, request: HttpRequest): Unit =
    val path = BodyCap.Route.segments(QueryStringDecoder(request.uri).rawPath)
    routes.find(_.caps(request.method.name, path)) match
      case None =>
        val _ = reading.getAndSet(BodyCap.Reading.Passing)
        val _ = context.fireChannelRead(request)
      case Some(route) =>
        if route.exceeded(HttpUtil.getContentLength(request, 0L)) then
          refused(context, request, route, answered = false)
        else
          val _ = reading.getAndSet(BodyCap.Reading.Counting(route, read = 0L, answered = false))
          request match
            case _: LastHttpContent => ()
            case _                  => if route.pace == BodyCap.Pace.Paced then paced(context, on = true)
          val _ = context.fireChannelRead(request)

  private def continued(context: ChannelHandlerContext, content: HttpContent): Unit =
    reading.get match
      case BodyCap.Reading.Passing                         => val _ = context.fireChannelRead(content)
      case BodyCap.Reading.Refused                         => val _ = ReferenceCountUtil.release(content)
      case BodyCap.Reading.Counting(route, read, answered) =>
        val total = read + content.content.readableBytes
        if route.exceeded(total) then refused(context, content, route, answered)
        else
          val next = content match
            case _: LastHttpContent => BodyCap.Reading.Passing
            case _                  => BodyCap.Reading.Counting(route, total, answered)
          val _ = reading.getAndSet(next)
          if next == BodyCap.Reading.Passing && route.pace == BodyCap.Pace.Paced then paced(context, on = false)
          val _ = context.fireChannelRead(content)

  override def exceptionCaught(context: ChannelHandlerContext, cause: Throwable): Unit =
    Logger.root.warn(s"HTTP connection from ${context.channel.remoteAddress.toString} failed: ${cause.toString}")
    val _ = context.fireExceptionCaught(cause)

  private def paced(context: ChannelHandlerContext, on: Boolean): Unit =
    val _ = context.channel.config.setAutoRead(!on)

  private def refused(context: ChannelHandlerContext, message: Object, route: BodyCap.Route, answered: Boolean): Unit =
    Logger.root.warn(
      s"refused a request body over ${route.limit.toString} bytes from ${context.channel.remoteAddress.toString}" +
        (if answered then " after the answer was sent: connection closed" else "")
    )
    val _ = reading.getAndSet(BodyCap.Reading.Refused)
    val _ = ReferenceCountUtil.release(message)
    if answered then
      val _ = context.close()
    else
      val body = Unpooled.copiedBuffer(route.refusal.json, UTF_8)
      val response = DefaultFullHttpResponse(
        HttpVersion.HTTP_1_1,
        HttpResponseStatus.valueOf(route.refusal.status),
        body
      )
      val _ = response.headers
        .set(HttpHeaderNames.CONTENT_TYPE, HttpHeaderValues.APPLICATION_JSON)
        .setInt(HttpHeaderNames.CONTENT_LENGTH, body.readableBytes)
        .set(HttpHeaderNames.CONNECTION, HttpHeaderValues.CLOSE)
      val _ = context.writeAndFlush(response).addListener(ChannelFutureListener.CLOSE)

object BodyCap:
  final case class Refusal(status: Int, json: String)

  private[server] type Limit = Limit.T
  private[server] object Limit extends Newtype[Long, Pure]:
    def bounded(limit: Limit, endpoint: ServerEndpoint[Any, Identity]): ServerEndpoint[Any, Identity] =
      import sttp.tapir.server.model.EndpointExtensions.*
      endpoint.maxRequestBodyLength(unwrap(limit))

    def exceeded(limit: Limit, bytes: Long): Boolean = bytes > unwrap(limit)

    def streamed: Limit = carry(Long.MaxValue)

    def refusal(limit: Limit, registry: Registry): Refusal =
      val (status, error) = registry.oversized(unwrap(limit))
      Refusal(status.code, writeToString(error))

  enum Segment derives CanEqual:
    case Fixed(text: String)
    case One
    case Rest

  object Segment:
    private[server] def capturedOne: String = "{}"
    private[server] def capturedRest: String = "**"

    def of(shown: String): Segment =
      if shown == capturedOne then One else if shown == capturedRest then Rest else Fixed(shown)

    @tailrec
    def matches(pattern: List[Segment], path: List[String]): Boolean = (pattern, path) match
      case (Nil, Nil)                          => true
      case (Nil, _ :: _)                       => false
      case (Rest :: _, _)                      => true
      case (One :: _, Nil)                     => false
      case (Fixed(_) :: _, Nil)                => false
      case (One :: more, _ :: rest)            => matches(more, rest)
      case (Fixed(text) :: more, head :: rest) => if text == head then matches(more, rest) else false

  enum Pace derives CanEqual:
    case Paced, Free

  final case class Route(
      method: Option[String],
      path: Vector[Segment],
      limit: Limit,
      refusal: Refusal,
      pace: Pace
  ):
    def caps(asked: String, segments: Vector[String]): Boolean =
      method.forall(_.equalsIgnoreCase(asked)) && Segment.matches(path.toList, segments.toList)

    def exceeded(bytes: Long): Boolean = Limit.exceeded(limit, bytes)

  object Route:
    def everything(limit: Limit, refusal: Refusal): Route =
      Route(None, Vector(Segment.Rest), limit, refusal, Pace.Free)

    def of(endpoint: AnyEndpoint, limit: Limit, refusal: Refusal): Route =
      val template = endpoint.showPathTemplate(
        showPathParam = (_, _) => Segment.capturedOne,
        showQueryParam = None,
        showNoPathAs = "",
        showPathsAs = Some(Segment.capturedRest),
        showQueryParamsAs = None
      )
      Route(endpoint.method.map(_.method), segments(template).map(Segment.of), limit, refusal, Pace.Paced)

    def segments(path: String): Vector[String] = path.split('/').toVector.filter(_.nonEmpty)

  enum Reading derives CanEqual:
    case Passing
    case Counting(route: Route, read: Long, answered: Boolean)
    case Refused

    def responded: Reading = this match
      case Passing                  => Passing
      case Refused                  => Refused
      case Counting(route, read, _) => Counting(route, read, answered = true)

  def installed(routes: Vector[Route]): NettyConfig => (ChannelPipeline, ChannelHandler) => Unit =
    config =>
      (pipeline, handler) =>
        NettyConfig.defaultInitPipeline(config)(pipeline, handler)
        Option(pipeline.context(classOf[HttpServerCodec])).foreach { codec =>
          val _ = pipeline.addAfter(codec.name, "bodyCap", BodyCap(routes))
        }
