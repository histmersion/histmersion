package com.histmersion
package server

import api.kernel.problem.Problem as WireProblem
import domain.kernel.problem.Problem
import kernel.Newtype
import kernel.boundary.text.Show.shown
import operations.registry.Answers
import util.log.{LogInbox, LogService, LogWriter, Query, Recording, Trace, Tracing}
import util.log.LogService.Event
import util.runtime.Periodic

import io.github.iltotore.iron.constraint.any.Pure
import io.netty.channel.ChannelPromise
import io.netty.channel.{ChannelDuplexHandler, ChannelFutureListener, ChannelHandlerContext, ChannelPipeline}
import io.netty.handler.codec.http.{
  HttpRequest,
  HttpResponse,
  HttpServerCodec,
  HttpStatusClass,
  LastHttpContent,
  QueryStringDecoder
}
import scribe.Logger
import sttp.model.{Header, StatusCode}
import sttp.monad.MonadError
import sttp.shared.Identity
import sttp.tapir.AnyEndpoint
import sttp.tapir.model.ServerRequest
import sttp.tapir.server.ServerEndpoint
import sttp.tapir.server.interceptor.*
import sttp.tapir.server.interpreter.BodyListener
import sttp.tapir.server.model.ServerResponse

import java.time.Clock
import java.util.concurrent.atomic.AtomicReference

import scala.caps.SharedCapability

final class ServerLog(
    val service: LogService,
    val writer: LogWriter,
    inbox: LogInbox,
    val tracing: Tracing,
    recording: Recording,
    clock: Clock,
    val pages: Query.Limits
) extends SharedCapability:
  val periodic: Periodic.Monitor = Periodic.Monitor(new Periodic.Report:
    def failed(status: Periodic.Status): Unit =
      val problem = Event.ProblemCase.lift.carried(ServerLog.Text.lifted(s"background.${status.name.shown}"))
      val span = tracing.opened(None, Event.Actor.Worker)
      span.record(inbox, Vector.empty, Event.What.ProblemRaised(id = None, problem = problem))
      val message =
        s"background task ${status.name.shown} failed ${status.failures.shown} time(s); retry in ${status.retryIn.toString}"
      status.lastFailure.foreach {
        case Periodic.Failure.Thrown(cause)     => Logger.root.error(message, cause)
        case Periodic.Failure.Refused(problems) => Logger.root.error(s"$message: ${problems.toString}")
      })

  private[server] def requests: RequestInterceptor[Identity] = ServerLog.Requests(inbox, tracing, recording, clock)

  def answers(underlying: Answers): Answers = ServerLog.Answered(underlying, inbox, tracing)

  private[server] def departures(endpoints: Vector[AnyEndpoint]): ChannelPipeline => Unit =
    val routes = endpoints.map(ServerLog.Departures.Route.of)
    pipeline =>
      Option(pipeline.context(classOf[HttpServerCodec])).foreach { codec =>
        val _ = pipeline.addAfter(
          codec.name,
          "departures",
          ServerLog.Departures(routes = routes, inbox = inbox, tracing = tracing, recording = recording, clock = clock)
        )
      }

object ServerLog:
  def traceHeader: String = "Histmersion-Trace"

  def labelHeader: String = "Histmersion-Trace-Label"

  def unclassified: WireProblem =
    WireProblem(
      WireProblem.Group("server"),
      WireProblem.Case("Unclassified"),
      WireProblem.Text("the server met a problem it has no words for")
    )

  private def unmatched: Event.Operation = Event.Operation("(no route)")

  final class Answered(underlying: Answers, inbox: LogInbox, tracing: Tracing) extends Answers:
    def wire(problem: Problem): WireProblem =
      val entry = underlying.wire(problem)
      if entry.group == unclassified.group && entry.`case` == unclassified.`case` then
        Logger.root.error(s"answered ${entry.group.shown}.${entry.`case`.shown} for ${problem.toString}")
      val named = Text.lifted(s"${entry.group.shown}.${entry.`case`.shown}")
      tracing.span.foreach(
        _.record(
          inbox,
          Vector.empty,
          Event.What.ProblemRaised(id = None, problem = Event.ProblemCase.lift.carried(named))
        )
      )
      entry

  final class Requests(inbox: LogInbox, tracing: Tracing, recording: Recording, clock: Clock)
      extends RequestInterceptor[Identity]:
    private val matched = ThreadLocal.withInitial[Option[Event.Operation]](() => None)

    private val routes: EndpointInterceptor[Identity] = new EndpointInterceptor[Identity]:
      def apply[B](
          responder: Responder[Identity, B],
          next: EndpointHandler[Identity, B]
      ): EndpointHandler[Identity, B] =
        new EndpointHandler[Identity, B]:
          def onDecodeSuccess[A, U, I](ctx: DecodeSuccessContext[Identity, A, U, I])(using
              monad: MonadError[Identity],
              body: BodyListener[Identity, B]
          ): Identity[ServerResponse[B]] =
            matched.set(Some(operationOf(ctx.endpoint)))
            next.onDecodeSuccess(ctx)

          def onSecurityFailure[A](ctx: SecurityFailureContext[Identity, A])(using
              monad: MonadError[Identity],
              body: BodyListener[Identity, B]
          ): Identity[ServerResponse[B]] =
            matched.set(Some(operationOf(ctx.endpoint)))
            next.onSecurityFailure(ctx)

          def onDecodeFailure(ctx: DecodeFailureContext)(using
              monad: MonadError[Identity],
              body: BodyListener[Identity, B]
          ): Identity[Option[ServerResponse[B]]] =
            val answer = next.onDecodeFailure(ctx)
            if answer.isDefined then matched.set(Some(operationOf(ctx.endpoint)))
            answer

    def apply[R, B](
        responder: Responder[Identity, B],
        requestHandler: EndpointInterceptor[Identity] => RequestHandler[Identity, R, B]
    ): RequestHandler[Identity, R, B] =
      val next = requestHandler(routes)
      new RequestHandler[Identity, R, B]:
        def apply(request: ServerRequest, endpoints: List[ServerEndpoint[R, Identity]])(using
            monad: MonadError[Identity]
        ): RequestResult[B] =
          val method = Event.Method.lift.carried(Text.lifted(request.method.method))
          val path =
            Recording.Path.lift.carried(Text.lifted(request.uri.pathSegments.segments.map(_.v).mkString("/", "/", "")))
          val label =
            request.header(labelHeader).flatMap(header => Trace.Label.lift.carried(Text.lifted(header)).present)
          val span = tracing.opened(label, Event.Actor.Client)
          val started = Event.At.of(clock)
          matched.set(None)
          val result = tracing.within(span)(next(request, endpoints))
          val operation = matched.get().getOrElse(unmatched)
          matched.set(None)
          val status = result match
            case RequestResult.Response(response, _) => Event.Status.lift.carried(Number.lifted(response.code.code))
            case _: RequestResult.Failure => Event.Status.lift.carried(Number.lifted(StatusCode.NotFound.code))
          recording.treatment(method, path) match
            case Recording.Treatment.Counted  => inbox.count(operation.by(method), status.keeping)
            case Recording.Treatment.Recorded =>
              span.record(
                inbox,
                Vector(span.trace.subject),
                Event.What.RequestAnswered(
                  operation = operation,
                  method = method,
                  status = status,
                  ms = Event.Millis.between(started, Event.At.of(clock)),
                  client = request.connectionInfo.remote.map(address =>
                    Event.Client.lift.carried(Text.lifted(address.getAddress.getHostAddress))
                  ),
                  search = request.queryParameters
                    .get("q")
                    .flatMap(words => Event.Search.lift.carried(Text.lifted(words)).present)
                )
              )
          result match
            case RequestResult.Response(response, source) =>
              RequestResult.Response[B](response.addHeaders(Seq(Header(traceHeader, span.trace.id.shown))), source)
            case failure: RequestResult.Failure => failure

  private def operationOf(endpoint: AnyEndpoint): Event.Operation =
    Event.Operation.lift.carried(Text.lifted(endpoint.showPathTemplate(showQueryParam = None)))

  final class Departures(
      routes: Vector[Departures.Route],
      inbox: LogInbox,
      tracing: Tracing,
      recording: Recording,
      clock: Clock
  ) extends ChannelDuplexHandler:
    private val open = AtomicReference[Option[Departures.Open]](None)

    override def channelRead(context: ChannelHandlerContext, message: Object): Unit =
      message match
        case request: HttpRequest =>
          open.set(
            Some(
              Departures.Open(
                method = request.method.name,
                path = QueryStringDecoder(request.uri).rawPath,
                started = Event.At.of(clock)
              )
            )
          )
        case _ => ()
      val _ = context.fireChannelRead(message)

    override def write(context: ChannelHandlerContext, message: Object, promise: ChannelPromise): Unit =
      message match
        case response: HttpResponse if HttpStatusClass.INFORMATIONAL.contains(response.status.code) =>
          val _ = context.write(message, promise)
        case _: LastHttpContent =>
          val answering = open.get
          val tracked = promise.unvoid()
          val answered: ChannelFutureListener = written =>
            if written.isSuccess then
              val _ = open.compareAndSet(answering, None)
          val _ = tracked.addListener(answered)
          val _ = context.write(message, tracked)
        case _ => val _ = context.write(message, promise)

    override def channelInactive(context: ChannelHandlerContext): Unit =
      open.getAndSet(None).foreach(abandoned)
      val _ = context.fireChannelInactive()

    private def abandoned(request: Departures.Open): Unit =
      val method = Event.Method.lift.carried(Text.lifted(request.method))
      val path = Recording.Path.lift.carried(Text.lifted(request.path))
      recording.treatment(method, path) match
        case Recording.Treatment.Counted  => ()
        case Recording.Treatment.Recorded =>
          val span = tracing.opened(None, Event.Actor.Client)
          span.record(
            inbox,
            Vector.empty,
            Event.What.RequestAbandoned(
              operation = Departures.Route.operation(routes = routes, method = request.method, path = request.path),
              method = method,
              ms = Event.Millis.between(started = request.started, ended = Event.At.of(clock))
            )
          )

  object Departures:
    final case class Open(method: String, path: String, started: Event.At)

    final case class Route(method: Option[String], path: Vector[BodyCap.Segment], operation: Event.Operation)

    object Route:
      def of(endpoint: AnyEndpoint): Route =
        val template = endpoint.showPathTemplate(
          showPathParam = (_, _) => BodyCap.Segment.capturedOne,
          showQueryParam = None,
          showNoPathAs = "",
          showPathsAs = Some(BodyCap.Segment.capturedRest),
          showQueryParamsAs = None
        )
        Route(
          method = endpoint.method.map(_.method),
          path = BodyCap.Route.segments(template).map(BodyCap.Segment.of),
          operation = operationOf(endpoint)
        )

      def operation(routes: Vector[Route], method: String, path: String): Event.Operation =
        val segments = BodyCap.Route.segments(path).toList
        routes
          .find(route =>
            route.method.forall(_.equalsIgnoreCase(method)) && BodyCap.Segment.matches(route.path.toList, segments)
          )
          .fold(unmatched)(_.operation)

  private type Text = Text.T
  private object Text extends Newtype[String, Pure]:
    private[ServerLog] def lifted(raw: String): Text = carry(raw)

  private type Number = Number.T
  private object Number extends Newtype[Int, Pure]:
    private[ServerLog] def lifted(raw: Int): Number = carry(raw)
