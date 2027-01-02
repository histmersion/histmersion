package com.histmersion
package server

import api.jobs.JobInfo
import api.media.covers.MediaCovers
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.media.assets.{Bytes, MediaRole, Mime, Name, NewFigure}
import domain.media.imports.MediaJobRunner
import kernel.boundary.text.Show.shown
import util.jobs.{Job, JobsControllers}
import util.jobs.verified.Stage
import util.runtime.Scope
import util.settings.{Access, Roles}

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import munit.FunSuite
import sttp.client4.{basicRequest, DefaultSyncBackend, SyncBackend}
import sttp.model.Uri
import sttp.tapir.server.netty.sync.NettySyncServer

final class CoversRoutesSuite extends FunSuite:
  private def served[A](role: Roles.Name)(use: (DataComposition, SyncBackend, Int) -> A): A =
    val loopback = Access.Written("127.0.0.0/8").network.getOrElse(fail("no network"))
    val composition = TestDataComposition.Boot(TestDataDefaults.bundled, Vector(loopback), role).composition
    given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
    given Granted.MediaWrite = Granted.MediaWrite(Principal.Local)
    val creator = Creator.unrecorded
    val _ = composition.sources
      .put(AssetServiceContract.key, AssetServiceContract.written, creator)
      .getOrElse(fail("no source"))
    val figure = NewFigure(
      Name("fit.png"),
      Mime("image/png"),
      Bytes.from(Vector[Byte](1)),
      Some(NewFigure.Width(400)),
      Some(NewFigure.Height(300))
    )
    val _ =
      composition.assets.addFigures(AssetServiceContract.source, Vector(figure), creator).getOrElse(fail("no figure"))
    Scope.supervisedWith(composition) {
      val binding = summon[Scope].lendingWith(composition)(
        NettySyncServer(composition.options).host("127.0.0.1").port(0).addEndpoints(composition.served.toList).start()
      )
      val client = DefaultSyncBackend()
      try use(composition, client, binding.port)
      finally client.close()
    }

  private def send(client: SyncBackend, port: Int, path: String, body: String): (Int, String) =
    val response = basicRequest
      .post(Uri.unsafeParse(s"http://127.0.0.1:$port$path"))
      .header("Content-Type", "application/json")
      .header("Accept", "application/json, text/event-stream")
      .body(body)
      .send(client)
    (response.code.code, response.body.merge)

  test("the production covers route previews without writes, refuses bulk applies, and starts a queued 202 job"):
    served(TestDataDefaults.owner) { (composition, client, port) =>
      val preview = send(client, port, path = "/api/media/covers", body = """{"covers":false}""")
      assertEquals(preview._1, 200)
      val report = readFromString[MediaCovers.Report](preview._2)
      assertEquals(report.dryRun, MediaCovers.Flag(literal = true))
      assertEquals(report.sources, MediaCovers.Count(1))
      assertEquals(report.illustrations, MediaCovers.Count(1))
      assertEquals(
        composition.sourceDisplays.sourcePicture(AssetServiceContract.source, MediaRole.Illustration),
        Right(None)
      )
      assertEquals(send(client, port, path = "/api/media/covers", body = """{"dryRun":false}""")._1, 400)
      assertEquals(send(client, port, path = "/api/media/covers/job", body = """{"dryRun":true}""")._1, 400)
      assertEquals(send(client, port, path = "/api/media/covers", body = """{"unknown":1}""")._1, 400)
      val started = send(client, port, path = "/api/media/covers/job", body = """{"dryRun":false,"covers":false}""")
      assertEquals(started._1, 202)
      val info = readFromString[JobInfo](started._2)
      assertEquals(info.status.shown, "queued")
      assertEquals(
        composition.sourceDisplays.sourcePicture(AssetServiceContract.source, MediaRole.Illustration),
        Right(None)
      )
      assert(send(client, port, path = "/api/media/covers/job", body = """{"dryRun":false,"covers":false}""")._1 != 202)
      val queued = composition.jobs.pending(MediaJobRunner.covers.kind).getOrElse(fail("no job")).head
      assertEquals(queued.creator, Creator.Unattributed(Creator.Surface.Rest))
      val _ = composition.mediaRunner.drain().getOrElse(fail("worker failed"))
      val done = composition.jobs.findWritten(Job.Written.lift.carried(info.id)).getOrElse(fail("no completed job"))
      assertEquals(done.stage, Stage.Done)
      assert(JobsControllers.info(done).detail.flatMap(_.media).exists(_.shown.contains("1 illustration")))
      assert(
        composition.sourceDisplays
          .sourcePicture(AssetServiceContract.source, MediaRole.Illustration)
          .toOption
          .flatten
          .nonEmpty
      )
    }

  test("the production MCP projection starts the same retained covers worker with MCP provenance"):
    served(TestDataDefaults.owner) { (composition, client, port) =>
      val response = send(
        client,
        port,
        path = "/mcp",
        body =
          """{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"media_covers_job","arguments":{"body":{"dryRun":false,"covers":false}}}}"""
      )
      assertEquals(response._1, 200)
      assert(!response._2.contains("\"isError\":true"), response._2)
      val queued = composition.jobs.pending(MediaJobRunner.covers.kind).fold(_ => fail("no job"), identity)
      assertEquals(queued.size, 1)
      assertEquals(queued.head.creator, Creator.Unattributed(Creator.Surface.Mcp))
      val _ = composition.mediaRunner.drain().getOrElse(fail("worker failed"))
      assertEquals(composition.jobs.find(queued.head.id).map(_.stage), Right(Stage.Done))
    }

  test("read-only callers cannot preview or enqueue source picture writes on HTTP or MCP"):
    served(TestDataDefaults.reader) { (composition, client, port) =>
      assertEquals(send(client, port, path = "/api/media/covers", body = "{}")._1, 403)
      assertEquals(send(client, port, path = "/api/media/covers/job", body = """{"dryRun":false}""")._1, 403)
      val response = send(
        client,
        port,
        path = "/mcp",
        body =
          """{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"media_covers_job","arguments":{"body":{"dryRun":false}}}}"""
      )
      assertEquals(response._1, 200)
      assert(response._2.contains("Unknown tool: media_covers_job"), response._2)
      assertEquals(composition.jobs.pending(MediaJobRunner.covers.kind), Right(Vector.empty))
    }
