package com.histmersion.cli.kernel

import com.histmersion.api.kernel.operation.Command
import scala.util.control.NonFatal
import sttp.client4.{basicRequest, DefaultSyncBackend, SyncBackend}
import sttp.model.{HeaderNames, Uri}

trait Transport:
  def send(request: Transport.Request): Either[Transport.Unreachable, Transport.Answer]

object Transport:
  final case class Request(
      method: Command.Method,
      url: Uri,
      body: Option[String],
      key: Option[String],
      contentType: Option[String] = None
  )

  final case class Answer(status: Int, body: String) derives CanEqual:
    def succeeded: Answer.Kind = if status >= 200 && status < 300 then Answer.Kind.Success else Answer.Kind.Failure

  object Answer:
    enum Kind derives CanEqual:
      case Success, Failure

  final case class Unreachable(url: Uri, reason: String)

  def live[A](work: Transport => A): A =
    val backend = DefaultSyncBackend()
    try work(Live(backend))
    finally backend.close()

  def scripted(answer: Request -> Either[Unreachable, Answer]): Transport = Scripted(answer)

  final private class Live(backend: SyncBackend) extends Transport:
    def send(request: Request): Either[Unreachable, Answer] =
      val prepared = basicRequest.method(Command.sent(request.method), request.url)
      val keyed = request.key.fold(prepared)(key => prepared.header(HeaderNames.Authorization, s"Bearer $key"))
      val bodied = request.body.fold(keyed)(body =>
        keyed.contentType(request.contentType.getOrElse("application/json")).body(body)
      )
      try
        val answer = bodied.send(backend)
        Right(Answer(answer.code.code, answer.body.merge))
      catch case NonFatal(failure) => Left(Unreachable(request.url, String.valueOf(failure)))

  final private class Scripted(answer: Request -> Either[Unreachable, Answer]) extends Transport:
    def send(request: Request): Either[Unreachable, Answer] = answer(request)
