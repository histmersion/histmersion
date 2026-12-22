package com.histmersion
package server

import api.jobs.JobInfo
import api.media.imports.{ImportOperations, MediaImport}
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.kernel.rights.Licence
import domain.media.assets.Asset
import domain.media.imports.{
  CollectionImport,
  ImportCheck,
  ImportHandlers,
  ImportJobPresentation,
  ImportProvider,
  ImportProviders,
  ImportReports,
  ImportsControllers,
  ImportTarget,
  MediaImporter,
  MediaJobRunner,
  MediaJobs,
  MediaStore
}
import kernel.boundary.text.Show.shown
import operations.registry.{Mcp, Tool}
import util.jobs.{Job, JobsControllers}
import util.runtime.Scope
import util.settings.{Access, Roles}

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import munit.FunSuite
import sttp.client4.{basicRequest, DefaultSyncBackend}
import sttp.model.{Method, Uri}
import sttp.tapir.server.netty.NettyConfig
import sttp.tapir.server.netty.sync.NettySyncServer

import java.util.concurrent.atomic.AtomicReference

import scala.caps.SharedCapability
import scala.io.Source

abstract class ImportsSurfaceContract extends FunSuite:
  protected def fixture[A](use: MediaStoreContract.Fixture => A): A

  private def loaded[A](answer: Either[Problems, A]): A = answer.fold(problems => fail(problems.toString), identity)

  final private class Rig(world: MediaStoreContract.Fixture, role: Roles.Name) extends SharedCapability:
    private val importedBy = AtomicReference(Vector.empty[Creator])
    def creators: Vector[Creator] = importedBy.get()
    val provider = ImportProvider.of(ImportProvider.Name("fixture"))
    val candidates = Vector(MediaStoreContract.first, MediaStoreContract.second).map(target =>
      ImportTarget(
        target,
        Some(ImportCheck.Qid("Q1")),
        ImportTarget.Count(1),
        ImportTarget.Count(1),
        ImportTarget.Preference.Site,
        ImportTarget.Mapped.Yes,
        Set.empty
      )
    )
    private val context = CollectionImport.Context(Map.empty, Map.empty, Map.empty)
    private val targets = new MediaJobs.Targets:
      def snapshot(query: ImportTarget.Query): Either[Problems, MediaJobs.Snapshot] = Right(
        MediaJobs.Snapshot(candidates, context)
      )
    private val providers = new ImportProviders:
      def list: Either[Problems, Vector[ImportProvider.Info]] = Right(
        Vector(
          ImportProvider.Info(
            provider,
            title = ImportProvider.Text("Fixture"),
            description = ImportProvider.Text("Fixture pictures"),
            plugin = ImportProvider.Text("fixture-media"),
            subjects = ImportProvider.Subjects.Both,
            origin = ImportProvider.Origin.Plugin,
            licences = Licence.AllowList("cc0")
          )
        )
      )
      def resolve(name: ImportProvider.Name): Either[Problems, ImportProvider.Resolved] =
        list.map(infos => ImportProvider.Resolved(infos.head, ImportTarget.Selection.Wikidata, MediaImporter.Rule.Own))
      def part(
          provider: Asset.Provider,
          targets: Vector[ImportTarget],
          context: CollectionImport.Context,
          dryRun: CollectionImport.DryRun,
          refresh: ImportTarget.Refresh,
          creator: Creator
      )(using Granted.MediaWrite): Either[Problems, CollectionImport.Report] =
        val _ = importedBy.updateAndGet(_ :+ creator)
        val found = CollectionImport.Found(
          Vector.empty,
          targets.map(target => MediaStore.Check(target.target, target.qid)),
          Vector.empty,
          asked = targets
        )
        val plan = MediaImporter.Plan(Vector.empty, Vector.empty)
        if dryRun == CollectionImport.DryRun.Preview then
          Right(CollectionImport.Report(found, plan, None, Vector.empty, Vector.empty))
        else
          world.store
            .commit(MediaStore.Part(provider, Vector.empty, Vector.empty, found.answered), creator)
            .map(written => CollectionImport.Report(found, plan, Some(written), Vector.empty, Vector.empty))
    private val loopback = Access.Written("127.0.0.0/8").network.getOrElse(fail("no network"))
    val composition = TestComposition(LibraryOracleServer.bundled, Vector(loopback), role).composition
    val runner: MediaJobRunner^ = MediaJobRunner(
      world.jobs,
      ImportJobPresentation(),
      composition.answers
    )
    private val controllers: ImportsControllers^ = ImportsControllers(
      providers,
      world.imports,
      targets,
      runner,
      new ImportReports(composition.answers, ImportReports.Samples(3)),
      ImportsControllers
        .Limits(defaultLimit = ImportTarget.Limit(50), maxLimit = ImportTarget.Limit(500), batch = MediaJobs.Batch(1)),
      JobsControllers.info
    )
    private val handlers: ImportHandlers^ = ImportHandlers(controllers, composition.authorizer)

    def served(requests: Vector[(String, String, String)]): Vector[(Int, String)] =
      val registry = composition.registry
      val rest = registry.rest[ImportOperations](ImportOperations, handlers)
      val tools = registry.tools[ImportOperations](ImportOperations, Tool.Rendering.of(ImportOperations))
      val endpoints = rest :+ registry.mcp(
        tools,
        rest,
        Mcp.About(name = "fixture", version = "fixture", path = Vector("mcp")),
        () => composition.mcpLimits.current
      )
      Scope.supervisedWith(this) {
        val binding = summon[Scope].lendingWith(this)(
          NettySyncServer(composition.options, NettyConfig.default.eventLoopConfig(NettyConfig.EventLoopConfig.nio))
            .host("127.0.0.1")
            .port(0)
            .addEndpoints(endpoints.toList)
            .start()
        )
        val client = DefaultSyncBackend()
        try
          requests.map { (method, path, body) =>
            val response = basicRequest
              .method(Method(method), Uri.unsafeParse(s"http://127.0.0.1:${binding.port}$path"))
              .header("Content-Type", "application/json")
              .header("Accept", "application/json, text/event-stream")
              .body(body)
              .send(client)
            (response.code.code, response.body.merge)
          }
        finally client.close()
      }

  test("HTTP starts answer 202 with a queued job and commit checkpoints only when the worker runs"):
    fixture { world =>
      val rig = Rig(world, TestComposition.owner)
      val responses = rig.served(
        Vector(
          ("POST", "/api/media/import/job", """{"provider":"fixture","dryRun":false}"""),
          ("POST", "/api/media/import/job", """{"provider":"fixture","dryRun":true}"""),
          ("POST", "/api/media/import", """{"provider":"fixture","dryRun":false}"""),
          ("POST", "/api/media/import", """{"provider":"fixture","dryRun":true,"unknown":1}"""),
          ("GET", "/api/media/providers", "")
        )
      )
      assertEquals(responses.map(_._1), Vector(202, 400, 400, 400, 200))
      assert(responses(3)._2.contains("unknown"), responses(3)._2)
      val bulk = Source.fromResource("oracle/media/imports.txt")
      val original = try bulk.getLines().dropWhile(_ != "## many, not as a job").drop(1).next()
      finally bulk.close()
      assert(responses(2)._2.contains(original.stripPrefix("refused: ")), responses(2)._2)
      val started = readFromString[JobInfo](responses.head._2)
      assertEquals(started.status.shown, "queued")
      assertEquals(started.detail.flatMap(_.media).map(_.shown), Some("fixture"))
      assertEquals(
        loaded(world.jobs.pending(MediaJobRunner.imports.kind)).head.creator,
        Creator.Unattributed(Creator.Surface.Rest)
      )
      assertEquals(world.imports.checks(rig.provider.check), Right(Vector.empty))
      loaded(rig.runner.drain())
      val finished = JobsControllers.info(loaded(world.jobs.findWritten(Job.Written.lift.carried(started.id))))
      assertEquals(finished.status.shown, "done")
      assertEquals(
        finished.progress.map(_.shown),
        Some("2 place(s)/event(s) asked · 2 batch(es) · 0 stored/refreshed · 0 linked · 0 failed")
      )
      assertEquals(
        finished.detail.flatMap(_.media).map(_.shown),
        finished.progress.map(progress => s"fixture · ${progress.shown}")
      )
      assertEquals(loaded(world.imports.checks(rig.provider.check)).size, 2)
      val imported = Creator.Automated(
        Creator.Part.Known(Creator.Plugin("fixture-media")),
        Creator.Part.Known(Creator.Workflow("media-import")),
        Creator.Part.Known(Creator.Agent.Code),
        Creator.Part.Known(Creator.Surface.Internal)
      )
      assertEquals(rig.creators, Vector.fill(2)(imported))
      val refresh = rig
        .served(Vector(("POST", "/api/media/import", """{"provider":"fixture","dryRun":true,"refresh":true}""")))
        .head
      assertEquals(refresh._1, 200)
      assertEquals(readFromString[MediaImport.Report](refresh._2).pending, MediaImport.Count(0))
    }

  test("MCP uses the same preview and job operations and enforces media write grants"):
    fixture { world =>
      val rig = Rig(world, TestComposition.owner)
      val responses = rig.served(
        Vector(
          (
            "POST",
            "/mcp",
            """{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"media_import","arguments":{"body":{"provider":"fixture","dryRun":true}}}}"""
          ),
          (
            "POST",
            "/mcp",
            """{"jsonrpc":"2.0","id":2,"method":"tools/call","params":{"name":"media_import_job","arguments":{"body":{"provider":"fixture","dryRun":false}}}}"""
          )
        )
      )
      assertEquals(responses.map(_._1), Vector(200, 200))
      assert(responses.head._2.contains("dry run — nothing stored"), responses.head._2)
      assert(responses.last._2.contains("started"), responses.last._2)
      assertEquals(loaded(world.jobs.pending(MediaJobRunner.imports.kind)).size, 1)
    }
    fixture { world =>
      val responses = Rig(world, TestComposition.reader).served(
        Vector(
          ("GET", "/api/media/providers", ""),
          ("POST", "/api/media/import/job", """{"provider":"fixture","dryRun":false}""")
        )
      )
      assertEquals(responses.map(_._1), Vector(403, 403))
      assertEquals(loaded(world.jobs.pending(MediaJobRunner.imports.kind)).size, 0)
    }
