package com.histmersion
package cli

import api.basemap.BasemapOperations
import api.catalogue.gazetteer.GazetteerOperations
import api.kernel.operation.Command
import cli.kernel.{Exit, Invocation, Shell, Transport}
import util.console.Console
import util.settings.Cli

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import munit.FunSuite
import sttp.model.Uri

import java.time.Duration

import scala.collection.mutable.ArrayBuffer

final class JobFollowingSuite extends FunSuite:
  final private class Recorded extends Console:
    val lines: ArrayBuffer[String] = ArrayBuffer.empty
    val problems: ArrayBuffer[String] = ArrayBuffer.empty
    def line(text: String): Unit = lines += text
    def problem(text: String): Unit = problems += text

  final private class Paused extends JobFollowing.Pause:
    val waits: ArrayBuffer[Duration] = ArrayBuffer.empty
    def pause(period: Duration): Unit = waits += period

  final private case class Followed(exit: Exit, lines: Vector[String], problems: Vector[String], waits: Vector[Long])

  private def limits(timeout: Cli.Following.Timeout): Cli.Following =
    Cli.Following(
      timeout = timeout,
      poll = Cli.Following.Poll(1000L),
      backoff = Cli.Following.Backoff(30L),
      failedPolls = Cli.Following.FailedPolls(5)
    )

  private def listing: String =
    writeToString(
      Command.Listing(
        Vector(
          GazetteerOperations.command(GazetteerOperations.Fetch),
          GazetteerOperations.command(GazetteerOperations.Sources)
        )
      )
    )

  private def job(status: String): String =
    s"""{"id":"j1","kind":"places-fetch","status":"$status","citekey":null,"progress":null,"problems":null,""" +
      """"sha256":null,"createdAt":"2026-12-05T10:15:30Z","updatedAt":"2026-12-05T10:15:30Z",""" +
      """"acquireItem":null,"detail":null}"""

  private def queued: String = job("queued")
  private def running: String = job("running")
  private def done: String = job("done")

  private def failed: String =
    job("failed").replace(
      """"problems":null""",
      """"problems":[{"group":"gazetteer","case":"Unreachable","text":"the extract cannot be fetched"}]"""
    )

  private def down: Either[Transport.Unreachable, Transport.Answer] =
    Left(Transport.Unreachable(url = Uri.unsafeParse("http://127.0.0.1:1/api/jobs/j1"), reason = "refused"))

  private def ran(
      polls: Vector[Either[Transport.Unreachable, Transport.Answer]],
      arguments: Vector[String],
      timeout: Cli.Following.Timeout
  ): Followed =
    val recorded = Recorded()
    val paused = Paused()
    val asked = Iterator.from(polls)
    val transport = Transport.scripted { request =>
      request.url.toString match
        case "http://127.0.0.1:1/api/commands"                     => Right(Transport.Answer(200, listing))
        case "http://127.0.0.1:1/api/places/fetch?source=geonames" =>
          Right(Transport.Answer(200, queued))
        case "http://127.0.0.1:1/api/places/sources" => Right(Transport.Answer(200, "[]"))
        case "http://127.0.0.1:1/api/jobs/j1"        =>
          if asked.hasNext then asked.next() else Right(Transport.Answer(200, running))
        case other => Right(Transport.Answer(404, s"no $other"))
    }
    val following = JobFollowing.every(limits(timeout), paused)
    val exit =
      Shell(
        transport,
        Shell.Reach(server = Some("http://127.0.0.1:1"), key = None),
        Shell.Rendering.raw,
        following = following
      )
        .run(arguments)(using recorded)
    Followed(
      exit = exit,
      lines = recorded.lines.toVector,
      problems = recorded.problems.toVector,
      waits = paused.waits.toVector.map(_.toMillis)
    )

  private def fetch: Vector[String] = Vector("places", "fetch", "--source", "geonames")

  test("a descriptor can request bounded following without a command-specific registration"):
    val recorded = Recorded()
    val paused = Paused()
    val following = JobFollowing(Vector.empty, limits(Cli.Following.Timeout(3L)), paused)
    val invocation = Invocation(
      GazetteerOperations.command(GazetteerOperations.Sources),
      Vector.empty,
      Vector.empty,
      None,
      following = Invocation.Following.Requested
    )
    val asking = new Shell.Asking:
      def get(path: Vector[String]): Either[Transport.Unreachable, Transport.Answer] =
        assertEquals(path, Vector("api", "jobs", "j1"))
        Right(Transport.Answer(200, done))
    assertEquals(following.followed(invocation, queued, asking, Shell.Asked.Yes)(using recorded), Some(Exit.Done))
    assertEquals(recorded.lines.toVector, Vector(done))
    assertEquals(paused.waits.toVector, Vector.empty)

  private def ok(body: String): Either[Transport.Unreachable, Transport.Answer] = Right(Transport.Answer(200, body))

  test("a started job is polled every second until it is done, then printed; the command exits 0"):
    val followed = ran(Vector(ok(running), ok(running), ok(done)), fetch, Cli.Following.Timeout(60L))
    assertEquals(followed.exit, Exit.Done, followed.problems.toString)
    assertEquals(followed.waits, Vector(1000L, 1000L))
    assertEquals(followed.lines, Vector("job `j1` (places-fetch): done"))
    assertEquals(
      followed.problems,
      Vector("job j1 started: queued", "job j1: running (0s)", "job j1: running (1s)")
    )

  test("a job that fails exits with a fault and says its problems, never 0"):
    val followed = ran(Vector(ok(failed)), fetch, Cli.Following.Timeout(60L))
    assertEquals(followed.exit, Exit.Fault)
    assertEquals(followed.problems.last, "job j1 failed: the extract cannot be fetched")

  test("checks that fail for a moment are asked again after a doubling wait, and the follow goes on"):
    val busy = Right(Transport.Answer(503, "busy"))
    val followed = ran(Vector(down, busy, down, ok(done)), fetch, Cli.Following.Timeout(60L))
    assertEquals(followed.exit, Exit.Done, followed.problems.toString)
    assertEquals(followed.waits, Vector(1000L, 2000L, 4000L))
    assert(followed.problems.contains("job j1: poll failed (2 of 5), asking again in 2s — the server answered 503"))

  test("five failed checks in a row end the follow as outcome unknown, naming the last state seen"):
    val followed = ran(Vector(ok(running), down, down, down, down, down), fetch, Cli.Following.Timeout(3600L))
    assertEquals(followed.exit, Exit.Unknown)
    assertEquals(followed.waits, Vector(1000L, 1000L, 2000L, 4000L, 8000L))
    assertEquals(
      followed.problems.last,
      "job j1: 5 poll(s) in a row failed (refused); last known state: running"
    )

  test("a job still running when the follow timeout runs out ends as outcome unknown; the job goes on"):
    val followed = ran(Vector.empty, fetch, Cli.Following.Timeout(3L))
    assertEquals(followed.exit, Exit.Unknown)
    assertEquals(followed.waits, Vector(1000L, 1000L, 1000L))
    assert(followed.problems.last.startsWith("job j1 was still running after 3s"), followed.problems.toString)

  test("a check the server refuses ends the follow at once with its own code"):
    val gone = Right(
      Transport.Answer(404, """{"outcome":"NotFound","problems":[{"group":"jobs","case":"Missing","text":"no job"}]}""")
    )
    val followed = ran(Vector(gone), fetch, Cli.Following.Timeout(60L))
    assertEquals(followed.exit, Exit.NotFound)
    assertEquals(followed.problems.last, "no job")

  test("--no-wait prints the started job and returns; --json prints only the final job's JSON"):
    val returned = ran(Vector(ok(done)), fetch :+ "--no-wait", Cli.Following.Timeout(60L))
    assertEquals(
      (returned.exit, returned.lines, returned.waits),
      (Exit.Done, Vector(queued), Vector.empty)
    )
    val json = ran(Vector(ok(done)), "--json" +: fetch, Cli.Following.Timeout(60L))
    assertEquals((json.exit, json.lines), (Exit.Done, Vector(done)))

  test("a command that starts no job is not followed"):
    val listed = ran(Vector.empty, Vector("places", "sources"), Cli.Following.Timeout(60L))
    assertEquals((listed.exit, listed.lines, listed.waits), (Exit.Done, Vector("[]"), Vector.empty))

  test("the commands that start a job are master's: init, places load and fetch, basemap fetch"):
    assertEquals(
      JobFollowing.started(BasemapOperations, BasemapOperations.Fetch),
      Vector(Command.Word("basemap"), Command.Word("fetch"))
    )
    assertEquals(
      JobFollowing.started(GazetteerOperations, GazetteerOperations.Init),
      Vector(Command.Word("init"))
    )
