package com.histmersion
package cli

import api.kernel.operation.Command
import api.media.covers.{CoverOperations, MediaCovers}
import cli.kernel.{Exit, Shell, Transport}
import util.console.Console
import util.settings.Cli

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import munit.FunSuite

import java.time.Duration

import scala.collection.mutable.ArrayBuffer

final class MediaCoversCommandSuite extends FunSuite:
  private def listing: String = writeToString(
    Command.Listing(
      Vector(
        CoverOperations.command(CoverOperations.Run),
        CoverOperations.command(CoverOperations.Start)
      )
    )
  )
  private def report: String =
    """{"dryRun":true,"sources":1,"covers":0,"illustrations":0,"lines":[],"skipped":[],"failed":[]}"""
  private def applied: String =
    """{"dryRun":false,"sources":1,"covers":1,"illustrations":0,"lines":[{"citekey":"book","role":"cover","provider":"calibre","detail":"Calibre id 42"}],"skipped":[],"failed":[]}"""
  private def job(status: String): String =
    s"""{"id":"j1","kind":"media-covers","status":"$status","citekey":null,"progress":null,"problems":null,"sha256":null,"createdAt":"2026-12-05T10:15:30Z","updatedAt":"2026-12-05T10:15:30Z","acquireItem":null,"detail":null}"""

  final private class Rig extends Console:
    val requests: ArrayBuffer[Transport.Request] = ArrayBuffer.empty
    val lines: ArrayBuffer[String] = ArrayBuffer.empty
    val problems: ArrayBuffer[String] = ArrayBuffer.empty
    def line(text: String): Unit = lines += text
    def problem(text: String): Unit = problems += text
    private val transport = Transport.scripted { request =>
      requests += request
      request.url.path.mkString("/") match
        case "api/commands"     => Right(Transport.Answer(200, listing))
        case "api/media/covers" =>
          val asked = readFromString[MediaCovers.Request](request.body.getOrElse(fail("no request")))
          Right(
            Transport.Answer(200, if asked.dryRun.contains(MediaCovers.Flag(literal = false)) then applied else report)
          )
        case "api/media/covers/job" => Right(Transport.Answer(202, job("queued")))
        case "api/jobs/j1"          => Right(Transport.Answer(200, job("done")))
        case other                  => fail(s"unexpected request $other")
    }
    private val pause = new JobFollowing.Pause:
      def pause(period: Duration): Unit = fail("a finished job needs no wait")
    def run(arguments: String*): Exit = Shell(
      transport,
      Shell.Reach(Some("http://127.0.0.1:1"), Some("fixture")),
      CatalogueRendering.every,
      following = JobFollowing.every(
        Cli.Following(
          Cli.Following.Timeout(3L),
          Cli.Following.Poll(1000L),
          Cli.Following.Backoff(30L),
          Cli.Following.FailedPolls(5)
        ),
        pause
      )
    ).run(arguments.toVector)(using this)
    def asked: MediaCovers.Request = readFromString[MediaCovers.Request](
      requests
        .find(_.url.path.mkString("/").startsWith("api/media/covers"))
        .flatMap(_.body)
        .getOrElse(fail("no covers request"))
    )

  test("covers preview projects source, ISBN and role switches into the shared report"):
    val rig = Rig()
    assertEquals(
      rig.run(
        "media",
        "covers",
        "--dry-run",
        "--citekey",
        "book",
        "--isbn",
        "9781234567890",
        "--no-illustrations",
        "--no-calibre",
        "--no-open-library",
        "--refresh",
        "--limit",
        "3"
      ),
      Exit.Done
    )
    assertEquals(rig.asked.dryRun, Some(MediaCovers.Flag(literal = true)))
    assertEquals(rig.asked.illustrations, Some(MediaCovers.Flag(literal = false)))
    assertEquals(rig.asked.calibre, Some(MediaCovers.Flag(literal = false)))
    assertEquals(rig.asked.openLibrary, Some(MediaCovers.Flag(literal = false)))
    assertEquals(rig.asked.isbn, Some(MediaCovers.Text("9781234567890")))
    assertEquals(rig.asked.limit, Some(MediaCovers.Limit(3)))
    assertEquals(rig.requests.size, 2)
    assert(rig.lines.head.contains("dry run — nothing stored"), rig.lines.toString)

  test("covers starts and follows a job by default through the authenticated transport"):
    val rig = Rig()
    assertEquals(rig.run("media", "covers"), Exit.Done)
    assertEquals(rig.asked.dryRun, Some(MediaCovers.Flag(literal = false)))
    assertEquals(rig.requests.size, 3)
    assert(rig.requests.forall(_.key.contains("fixture")))
    assert(rig.lines.head.contains("job `j1` (media-covers): done"), rig.lines.toString)

  test("covers no-wait returns its acknowledgement and preview JSON retains the report"):
    val started = Rig()
    assertEquals(started.run("media", "covers", "--no-wait"), Exit.Done)
    assertEquals(started.requests.size, 2)
    assert(started.lines.head.contains("media covers job `j1` started"), started.lines.toString)
    val preview = Rig()
    assertEquals(preview.run("media", "covers", "--dry-run", "--json"), Exit.Done)
    assertEquals(preview.lines.toVector, Vector(report))

  test("a named source applies synchronously and renders its detailed report without polling"):
    val rig = Rig()
    assertEquals(rig.run("media", "covers", "--citekey", "book"), Exit.Done)
    assertEquals(rig.asked.dryRun, Some(MediaCovers.Flag(literal = false)))
    assertEquals(rig.requests.last.url.path.mkString("/"), "api/media/covers")
    assertEquals(rig.requests.size, 2)
    assert(rig.lines.head.contains("Calibre id 42"), rig.lines.toString)
    assert(!rig.lines.head.contains("dry run"), rig.lines.toString)
    val json = Rig()
    assertEquals(json.run("media", "covers", "--citekey", "book", "--json"), Exit.Done)
    assertEquals(json.lines.toVector, Vector(applied))

  test("an explicit follow opts a named source into the job while blank source keys remain bulk jobs"):
    val rig = Rig()
    assertEquals(rig.run("media", "covers", "--citekey", "book", "--follow"), Exit.Done)
    assertEquals(rig.requests(1).url.path.mkString("/"), "api/media/covers/job")
    assertEquals(rig.requests.size, 3)
    val blank = Rig()
    assertEquals(blank.run("media", "covers", "--citekey", "  ", "--no-wait"), Exit.Done)
    assertEquals(blank.requests.last.url.path.mkString("/"), "api/media/covers/job")
