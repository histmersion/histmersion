package com.histmersion
package cli.kernel

import api.kernel.creator.Creation
import api.kernel.operation.Command
import api.kernel.problem.Error
import kernel.boundary.cli.NewtypeCli.spelled

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import sttp.client4.{asInputStreamAlwaysUnsafe, basicRequest, DefaultSyncBackend, SyncBackend}
import sttp.model.{HeaderNames, Uri}

import java.io.{InputStream, IOException}
import java.nio.charset.StandardCharsets.UTF_8
import java.time.{Clock, Duration, Instant}
import java.util.concurrent.atomic.{AtomicBoolean, AtomicInteger, AtomicReference}

import scala.caps.SharedCapability
import scala.concurrent.duration.Duration as RequestDuration
import scala.util.control.NonFatal

trait Transport:
  def pause(failures: Int): Unit =
    val _ = failures
  def now: Instant = Instant.EPOCH
  def expired(started: Instant): Boolean =
    val _ = started
    false
  def attempts: Int = 0
  def send(request: Transport.Request): Either[Transport.Unreachable, Transport.Answer]
  def upload(request: Transport.Request, source: FileAccess.Source^): Either[Transport.Unreachable, Transport.Answer] =
    val _ = source
    Left(Transport.Unreachable(request.url, "binary upload transport unavailable"))
  def download(request: Transport.Request, sink: FileAccess.Binary^): Either[Transport.Rejected, Unit] =
    val _ = sink
    Left(Transport.Rejected(Exit.Unavailable, s"binary transport unavailable: ${request.url.toString}"))

object Transport:
  final case class Following(timeout: Duration, poll: Duration, maximumBackoff: Duration, attempts: Int):
    def delay(failures: Int): Duration =
      var left = failures
      var delay = poll
      while left > 0 && delay.compareTo(maximumBackoff) < 0 do
        delay = if delay.compareTo(maximumBackoff.dividedBy(2L)) >= 0 then maximumBackoff else delay.multipliedBy(2L)
        left -= 1
      if delay.compareTo(maximumBackoff) > 0 then maximumBackoff else delay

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
  final case class Rejected(exit: Exit, reason: String)

  def rejected(status: Int, body: String): Rejected =
    try
      val error = readFromString[Error](body)
      Rejected(Exit.of(error.outcome), error.problems.toVector.map(_.text.spelled).mkString("; "))
    catch case NonFatal(_) => Rejected(Exit.Fault, s"the server refused the download: ${status.toString}")

  def live[A](
      chunkSize: Int,
      following: Following,
      clock: Clock,
      waitForProgress: Duration -> Unit,
      requested: Creation.Requested
  )(
      work: Transport => A
  ): A =
    val backend = DefaultSyncBackend()
    try work(Live(backend, chunkSize, following, clock, waitForProgress, requested))
    finally backend.close()

  def scripted(answer: Request -> Either[Unreachable, Answer]): Transport = Scripted(answer)

  final private class Live(
      backend: SyncBackend,
      chunkSize: Int,
      following: Following,
      clock: Clock,
      waitForProgress: Duration -> Unit,
      requested: Creation.Requested
  ) extends Transport:
    override def upload(request: Request, source: FileAccess.Source^): Either[Unreachable, Answer] =
      val prepared = basicRequest
        .method(Command.sent(request.method), request.url)
        .header(Creation.Requested.header, requested.written)
        .readTimeout(RequestDuration.fromNanos(following.timeout.toNanos))
      val keyed = request.key.fold(prepared)(key => prepared.header(HeaderNames.Authorization, s"Bearer $key"))
      try
        val answer = keyed.contentType("application/octet-stream").body(Uploading(source)).send(backend)
        Right(Answer(answer.code.code, answer.body.merge))
      catch case NonFatal(failure) => Left(Unreachable(request.url, String.valueOf(failure)))
    override def pause(failures: Int): Unit = waitForProgress(following.delay(failures))
    override def now: Instant = clock.instant()
    override def expired(started: Instant): Boolean = !clock.instant().isBefore(started.plus(following.timeout))
    override def attempts: Int = following.attempts
    override def download(request: Request, sink: FileAccess.Binary^): Either[Rejected, Unit] =
      val prepared = basicRequest
        .method(Command.sent(request.method), request.url)
        .readTimeout(RequestDuration.fromNanos(following.timeout.toNanos))
      val keyed = request.key.fold(prepared)(key => prepared.header(HeaderNames.Authorization, s"Bearer $key"))
      try
        val answer = keyed.response(asInputStreamAlwaysUnsafe).send(backend)
        val input = answer.body
        try
          if !answer.code.isSuccess then Left(rejected(answer.code.code, String(input.readNBytes(chunkSize), UTF_8)))
          else if chunkSize <= 0 then Left(Rejected(Exit.Usage, "the download chunk size must be positive"))
          else
            var received = 0L
            var result: Either[Rejected, Unit] = Right(())
            var bytes = input.readNBytes(chunkSize).toVector
            while bytes.nonEmpty && result.isRight do
              result = sink.write(bytes).left.map(reason => Rejected(Exit.Fault, reason))
              received += bytes.size.toLong
              if result.isRight then bytes = input.readNBytes(chunkSize).toVector
            result.flatMap { _ =>
              if answer.contentLength.exists(_ != received) then
                Left(Rejected(Exit.Unreachable, "the download ended before its declared length"))
              else Right(())
            }
        finally input.close()
      catch case NonFatal(failure) => Left(Rejected(Exit.Unreachable, s"download failed: ${String.valueOf(failure)}"))

    def send(request: Request): Either[Unreachable, Answer] =
      val timeout = if request.method == Command.Method.Get then following.maximumBackoff else following.timeout
      val prepared = basicRequest
        .method(Command.sent(request.method), request.url)
        .header(Creation.Requested.header, requested.written)
        .readTimeout(RequestDuration.fromNanos(timeout.toNanos))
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

  final private class Uploading(source: FileAccess.Source) extends InputStream, SharedCapability:
    private val current: AtomicReference[Vector[Byte]] = AtomicReference(Vector.empty[Byte])
    private val at = AtomicInteger(0)
    private val ended = AtomicBoolean(false)
    override def read(): Int =
      while !ended.get() && at.get() >= current.get().size do
        source.next() match
          case Left(reason)       => throw IOException(reason)
          case Right(None)        => ended.set(true)
          case Right(Some(bytes)) =>
            current.set(bytes)
            at.set(0)
      if ended.get() then -1 else current.get()(at.getAndIncrement()) & 255
