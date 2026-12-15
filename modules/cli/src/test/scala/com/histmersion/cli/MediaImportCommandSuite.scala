package com.histmersion
package cli

import api.kernel.operation.Command
import api.media.imports.{ImportOperations, MediaImport}
import cli.kernel.{Exit, Shell, Transport}
import util.console.Console
import util.settings.Cli

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import munit.FunSuite

import java.time.Duration

import scala.collection.mutable.ArrayBuffer

final class MediaImportCommandSuite extends FunSuite:
  private def listing: String = writeToString(
    Command.Listing(
      Vector(
        ImportOperations.command(ImportOperations.Providers),
        ImportOperations.command(ImportOperations.Run),
        ImportOperations.command(ImportOperations.Start)
      )
    )
  )
  private def report: String =
    """{"provider":"zq-own","dryRun":true,"targets":1,"items":0,"statements":0,"files":0,"byLicence":[],"byRole":[],"rejected":[],"stored":0,"updated":0,"linked":0,"categories":0,"revoked":[],"failed":[],"pending":0,"batches":0,"samples":[]}"""
  private def job(status: String): String =
    s"""{"id":"j1","kind":"media-import","status":"$status","citekey":null,"progress":null,"problems":null,"sha256":null,"createdAt":"2026-12-05T10:15:30Z","updatedAt":"2026-12-05T10:15:30Z","acquireItem":null,"detail":null}"""

  final private class Rig extends Console:
    val requests: ArrayBuffer[Transport.Request] = ArrayBuffer.empty
    val lines: ArrayBuffer[String] = ArrayBuffer.empty
    val problems: ArrayBuffer[String] = ArrayBuffer.empty
    def line(text: String): Unit = lines += text
    def problem(text: String): Unit = problems += text
    private val transport = Transport.scripted { request =>
      requests += request
      request.url.path.mkString("/") match
        case "api/commands"         => Right(Transport.Answer(200, listing))
        case "api/media/providers"  => Right(Transport.Answer(200, "[]"))
        case "api/media/import"     => Right(Transport.Answer(200, report))
        case "api/media/import/job" => Right(Transport.Answer(202, job("queued")))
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

    def asked: MediaImport.Request = readFromString[MediaImport.Request](
      requests
        .find(_.url.path.mkString("/").startsWith("api/media/import"))
        .flatMap(_.body)
        .getOrElse(fail("no import request"))
    )

  test("the import action projects its positional provider and options and renders the shared preview"):
    val rig = Rig()
    assertEquals(
      rig.run("media", "import", "zq-own", "--dry-run", "--limit", "3", "--place", "place", "--refresh"),
      Exit.Done
    )
    assertEquals(
      rig.asked,
      MediaImport.Request(
        Some(MediaImport.Provider("zq-own")),
        Some(MediaImport.DryRun(literal = true)),
        Some(MediaImport.Limit(3)),
        place = Some(MediaImport.Target("place")),
        event = None,
        Some(MediaImport.Refresh(literal = true))
      )
    )
    assertEquals(rig.requests.last.url.toString, "http://127.0.0.1:1/api/media/import")
    assert(rig.lines.head.contains("dry run — nothing stored"), rig.lines.toString)
    assertEquals(rig.problems.toVector, Vector.empty)

  test("applying with no-wait starts a job and renders the shared acknowledgement"):
    val rig = Rig()
    assertEquals(rig.run("media", "import", "zq-own", "--apply", "--event", "event", "--no-wait"), Exit.Done)
    assertEquals(rig.asked.dryRun, Some(MediaImport.DryRun(literal = false)))
    assertEquals(rig.asked.event, Some(MediaImport.Target("event")))
    assertEquals(rig.requests.size, 2)
    assert(rig.lines.head.contains("media import job `j1` started"), rig.lines.toString)

  test("an explicit follow uses the shared bounded job follower and JSON output"):
    val rig = Rig()
    assertEquals(rig.run("media", "import", "zq-own", "--apply", "--follow", "--json"), Exit.Done)
    assertEquals(rig.requests.size, 3)
    assertEquals(rig.lines.toVector, Vector(job("done")))
    assert(rig.requests.forall(_.key.contains("fixture")))

  test("a preview and JSON output preserve the report with no mutation or poll"):
    val rig = Rig()
    assertEquals(rig.run("media", "import", "zq-own", "--dry-run", "--json"), Exit.Done)
    assertEquals(rig.asked.dryRun, Some(MediaImport.DryRun(literal = true)))
    assertEquals(rig.lines.toVector, Vector(report))
    assertEquals(rig.requests.size, 2)

  test("the legacy action starts and follows a job by default"):
    val rig = Rig()
    assertEquals(rig.run("media", "import", "zq-own"), Exit.Done)
    assertEquals(rig.asked.dryRun, Some(MediaImport.DryRun(literal = false)))
    assertEquals(rig.requests.size, 3)
    assert(rig.lines.head.contains("job `j1` (media-import): done"), rig.lines.toString)
