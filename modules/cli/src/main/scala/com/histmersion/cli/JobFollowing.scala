package com.histmersion

import kernel.boundary.cli.NewtypeCli.spelled
import kernel.boundary.text.Show.shown

package cli {

  import api.basemap.BasemapOperations
  import api.catalogue.gazetteer.GazetteerOperations
  import api.jobs.{JobInfo, JobsOperations}
  import api.kernel.operation.{Catalogue, Command}
  import api.kernel.problem.Error
  import api.library.ingest.IngestOperations
  import cli.kernel.{Exit, Fields, Invocation, Shell, Transport}
  import util.console.Console
  import util.settings.Cli

  import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, JsonValueCodec}
  import sttp.model.StatusCode

  import java.time.Duration
  import java.util.concurrent.{CountDownLatch, TimeUnit}

  import scala.annotation.tailrec
  import scala.util.control.NonFatal

  final class JobFollowing(
      starting: Vector[Vector[Command.Word]],
      limits: Cli.Following,
      pause: JobFollowing.Pause,
      queueing: Vector[Vector[Command.Word]] = Vector.empty
  ) extends Shell.Following:
    import JobFollowing.*

    def followed(invocation: Invocation, body: String, asking: Shell.Asking, json: Shell.Asked)(using
        console: Console
    ): Option[Exit] =
      if queueing.contains(invocation.command.words) then Some(queued(body, asking, json))
      else started(invocation, body, asking, json)

    private def queued(body: String, asking: Shell.Asking, json: Shell.Asked)(using console: Console): Exit =
      Fields.decoded(body).toOption.flatMap(answer => Fields.at(answer, Vector("jobId"))).flatMap(_.asString) match
        case None =>
          console.line(body)
          console.problem("the job the command queued cannot be read, so it is not followed")
          Exit.Fault
        case Some(id) =>
          polled(asking.get(path(JobInfo.Id("job")).dropRight(1) :+ id)) match
            case Polled.Answered(job, _) =>
              if json == Shell.Asked.No then console.problem(s"job ${job.id.shown} queued: ${stateLine(job)}")
              follow(job.id, asking, json, waited = Duration.ZERO, failures = Cli.Following.Failures.none, last = job)
            case Polled.Refused(answer) => refused(answer, json)
            case Polled.Transient(why)  =>
              console.line(body)
              console.problem(s"job $id was queued, but its state cannot be read ($why)")
              Exit.Unknown
            case Polled.Garbled(answer) =>
              console.problem(s"the server's answer about job $id cannot be read: ${answer.body}")
              Exit.Fault

    private def started(invocation: Invocation, body: String, asking: Shell.Asking, json: Shell.Asked)(using
        console: Console
    ): Option[Exit] =
      Option
        .when(starting.contains(invocation.command.words) || invocation.following == Invocation.Following.Requested)(
          body
        )
        .map { started =>
          decoded[JobInfo](started) match
            case None =>
              console.line(started)
              console.problem("the job the command started cannot be read, so it is not followed")
              Exit.Fault
            case Some(job) =>
              if json == Shell.Asked.No then console.problem(s"job ${job.id.shown} started: ${stateLine(job)}")
              follow(job.id, asking, json, waited = Duration.ZERO, failures = Cli.Following.Failures.none, last = job)
        }

    @tailrec private def follow(
        id: JobInfo.Id,
        asking: Shell.Asking,
        json: Shell.Asked,
        waited: Duration,
        failures: Cli.Following.Failures,
        last: JobInfo
    )(using console: Console): Exit =
      polled(asking.get(path(id))) match
        case Polled.Answered(job, body) if terminal(job) => ended(job, body, json)
        case Polled.Answered(job, _) if exceeded(waited) =>
          console.problem(
            s"job ${id.shown} was still ${stateLine(job)} after ${waited.toSeconds.toString}s " +
              s"($timeoutSetting sets the wait); `histmersion jobs show ${id.shown}` shows how it ends"
          )
          Exit.Unknown
        case Polled.Answered(job, _) =>
          console.problem(s"job ${id.shown}: ${stateLine(job)} (${waited.toSeconds.toString}s)")
          pause.pause(limits.poll.period)
          follow(
            id,
            asking,
            json,
            waited = waited.plus(limits.poll.period),
            failures = Cli.Following.Failures.none,
            last = job
          )
        case Polled.Transient(why) if bears(failures.next) || exceeded(waited) =>
          console.problem(
            s"job ${id.shown}: ${failures.next.shown} poll(s) in a row failed ($why); " +
              s"last known state: ${stateLine(last)}"
          )
          Exit.Unknown
        case Polled.Transient(why) =>
          val wait = failures.next.waitAfter(limits.poll, limits.backoff)
          console.problem(
            s"job ${id.shown}: poll failed (${failures.next.shown} of ${limits.failedPolls.shown}), " +
              s"asking again in ${wait.toSeconds.toString}s — $why"
          )
          pause.pause(wait)
          follow(id, asking, json, waited = waited.plus(wait), failures = failures.next, last = last)
        case Polled.Refused(answer) => refused(answer, json)
        case Polled.Garbled(answer) =>
          console.problem(s"the server's answer about job ${id.shown} cannot be read: ${answer.body}")
          Exit.Fault

    private def exceeded(waited: Duration): Boolean = waited.compareTo(limits.timeout.period) >= 0

    private def bears(inARow: Cli.Following.Failures): Boolean =
      Ordering[Cli.Following.Failures].gteq(inARow, Cli.Following.Failures.borne(limits.failedPolls))

    private def ended(job: JobInfo, body: String, json: Shell.Asked)(using console: Console): Exit =
      console.line(if json == Shell.Asked.Yes then body
      else JobsOperations.markdown(JobsOperations.Show, job.id, job).spelled)
      if job.status == JobInfo.Status.Done then Exit.Done
      else
        console.problem(s"job ${job.id.shown} ${job.status.shown}: ${told(job)}")
        Exit.Fault

    private def refused(answer: Transport.Answer, json: Shell.Asked)(using console: Console): Exit =
      decoded[Error](answer.body) match
        case Some(error) =>
          if json == Shell.Asked.Yes then console.line(answer.body)
          else error.problems.toVector.foreach(problem => console.problem(problem.text.spelled))
          Exit.of(error.outcome)
        case None =>
          console.problem(s"the server answered ${answer.status.toString}: ${answer.body}")
          Exit.Fault

  object JobFollowing:
    trait Pause:
      def pause(period: Duration): Unit

    object Pause:
      def waiting: Pause = period =>
        val elapsed = CountDownLatch(1)
        val _ = elapsed.await(period.toNanos, TimeUnit.NANOSECONDS)

    def every(limits: Cli.Following, pause: Pause): JobFollowing =
      JobFollowing(
        starting = Vector(
          started(GazetteerOperations, GazetteerOperations.Init),
          started(GazetteerOperations, GazetteerOperations.Load),
          started(GazetteerOperations, GazetteerOperations.Fetch),
          started(BasemapOperations, BasemapOperations.Fetch)
        ),
        limits = limits,
        pause = pause,
        queueing =
          Vector(IngestOperations.words(IngestOperations.Upload), IngestOperations.words(IngestOperations.Reocr))
      )

    def started[Op[_, _], I](catalogue: Catalogue[Op], declared: Op[I, JobInfo]): Vector[Command.Word] =
      catalogue.words(declared)

    private def timeoutSetting: String = "cli.follow-timeout-seconds (HISTMERSION_FOLLOW_TIMEOUT)"

    private def unsettled: Set[JobInfo.Status] =
      Set(JobInfo.Status.Queued, JobInfo.Status.Running, JobInfo.Status.Paused)

    def terminal(job: JobInfo): Boolean = !unsettled.contains(job.status)

    def stateLine(job: JobInfo): String =
      val detail = job.progress.map(_.shown).orElse(job.problems.map(_ => told(job)))
      s"${job.status.shown}${detail.fold("")(text => s" — $text")}"

    private def told(job: JobInfo): String =
      job.problems.fold("no reason given")(_.toVector.map(_.text.spelled).mkString("; "))

    private def path(id: JobInfo.Id): Vector[String] =
      JobsOperations.operation(JobsOperations.Show).exchange.input.write(id).segments

    enum Polled derives CanEqual:
      case Answered(job: JobInfo, body: String)
      case Transient(why: String)
      case Refused(answer: Transport.Answer)
      case Garbled(answer: Transport.Answer)

    def polled(asked: Either[Transport.Unreachable, Transport.Answer]): Polled = asked match
      case Left(unreachable)                                  => Polled.Transient(unreachable.reason)
      case Right(answer) if transient.contains(answer.status) =>
        Polled.Transient(s"the server answered ${answer.status.toString}")
      case Right(answer) if answer.succeeded == Transport.Answer.Kind.Failure => Polled.Refused(answer)
      case Right(answer)                                                      =>
        decoded[JobInfo](answer.body).fold(Polled.Garbled(answer))(job => Polled.Answered(job, answer.body))

    private def transient: Set[Int] =
      Set(StatusCode.BadGateway, StatusCode.ServiceUnavailable, StatusCode.GatewayTimeout).map(_.code)

    private def decoded[A](text: String)(using codec: JsonValueCodec[A]): Option[A] =
      try Some(readFromString[A](text))
      catch case NonFatal(_) => None
}
