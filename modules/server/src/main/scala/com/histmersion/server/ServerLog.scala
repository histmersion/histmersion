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

  private type Text = Text.T
  private object Text extends Newtype[String, Pure]:
    private[ServerLog] def lifted(raw: String): Text = carry(raw)

  private type Number = Number.T
  private object Number extends Newtype[Int, Pure]:
    private[ServerLog] def lifted(raw: Int): Number = carry(raw)
