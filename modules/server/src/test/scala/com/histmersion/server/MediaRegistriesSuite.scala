package com.histmersion
package server

import api.kernel.operation.{Catalogue, Command, Operation, Surface}
import api.media.assets.AssetOperations
import api.media.covers.CoverOperations
import api.media.figures.FigureOperations
import api.media.imports.ImportOperations
import api.media.links.AssetLinkOperations
import api.media.pictures.PictureOperations
import domain.media.imports.MediaJobRunner
import util.runtime.Scope
import util.settings.Access

import munit.FunSuite
import sttp.client4.{basicRequest, DefaultSyncBackend}
import sttp.model.{Method, Uri}
import sttp.tapir.server.netty.sync.NettySyncServer

final class MediaRegistriesSuite extends FunSuite:
  private def expected[Op[_, _]](catalogue: Catalogue[Op]): Vector[Command] =
    catalogue.operations.flatMap { case Catalogue.Declared(declared) =>
      val command = catalogue.command(declared)
      catalogue.operation(declared).surfaces.offered.collect { case Surface.Cli => command }
    }

  private def tools[Op[_, _]](catalogue: Catalogue[Op]): Vector[Operation.Id] =
    catalogue.operations.flatMap { case Catalogue.Declared(declared) =>
      val operation = catalogue.operation(declared)
      operation.surfaces.offered.collect { case Surface.Mcp => operation.id }
    }

  test("the server publishes each declared media CLI command and entitlement exactly once"):
    val composition = TestComposition(LibraryOracleServer.bundled, Vector.empty, TestComposition.owner).composition
    val commands = expected(PictureOperations) ++ expected(AssetOperations) ++ expected(FigureOperations) ++ expected(
      AssetLinkOperations
    ) ++ expected(CoverOperations)
    commands.foreach { command =>
      assertEquals(composition.listing.commands.count(_.words == command.words), 1)
      assertEquals(composition.listing.commands.filter(_.words == command.words), Vector(command))
    }
    val requirements =
      PictureOperations.requirements ++ AssetOperations.requirements ++ FigureOperations.requirements ++ AssetLinkOperations.requirements
    requirements.foreach(requirement =>
      assertEquals(
        composition.requirements.all.count(found =>
          found.id == requirement.id && found.permission == requirement.permission
        ),
        1
      )
    )
    val names = composition.tools.map(_.name)
    (tools(PictureOperations) ++ tools(AssetOperations) ++ tools(AssetLinkOperations)).foreach(id =>
      assertEquals(names.count(_ == id), 1)
    )

  test("semantic link tools retain camel-case target filters while the HTTP descriptor retains snake case"):
    val composition = TestComposition(LibraryOracleServer.bundled, Vector.empty, TestComposition.owner).composition
    val parameters =
      composition.tools.filter(_.name == Operation.Id("asset_links")).flatMap(_.command.parameters.map(_.name))
    assertEquals(
      parameters.map(AssetLinkOperations.toolArgument),
      Vector(
        Command.Parameter.Name("citekey"),
        Command.Parameter.Name("asset"),
        Command.Parameter.Name("targetType"),
        Command.Parameter.Name("targetId")
      )
    )
    assertEquals(
      parameters,
      Vector(
        Command.Parameter.Name("citekey"),
        Command.Parameter.Name("asset"),
        Command.Parameter.Name("target_type"),
        Command.Parameter.Name("target_id")
      )
    )

  test("the binary Calibre cover upload is documented once with its write entitlement"):
    val composition = TestComposition(LibraryOracleServer.bundled, Vector.empty, TestComposition.owner).composition
    assertEquals(CoverOperations.operations.size, 3)
    assertEquals(CoverOperations.operation(CoverOperations.Put).surfaces.offered, Vector(Surface.Rest))
    CoverOperations.requirements.foreach { expected =>
      assertEquals(
        composition.requirements.all.count(found => found.id == expected.id && found.permission == expected.permission),
        1
      )
    }
    assertEquals(composition.tools.count(_.name == Operation.Id("media_put_cover")), 0)
    val route = CoverOperations.operation(CoverOperations.Put).endpoint.showShort
    assertEquals(composition.documented.count(_.showShort == route), 1)

  test("source picture batches publish their HTTP, MCP and CLI declarations with one shared media worker"):
    val composition = TestComposition(LibraryOracleServer.bundled, Vector.empty, TestComposition.owner).composition
    assertEquals(
      composition.tools
        .filter(tool => tool.name == Operation.Id("media_covers") || tool.name == Operation.Id("media_covers_job"))
        .map(_.name),
      Vector(Operation.Id("media_covers"), Operation.Id("media_covers_job"))
    )
    assertEquals(
      CoverOperations.command(CoverOperations.Run).projection.flatMap(_.action).map(_.target),
      Some(CoverOperations.words(CoverOperations.Start))
    )
    assertEquals(composition.jobKinds.entries.count(_.kind == MediaJobRunner.covers.kind), 1)

  test("media imports publish their HTTP, MCP and CLI declarations and entitlements exactly once"):
    val composition = TestComposition(LibraryOracleServer.bundled, Vector.empty, TestComposition.owner).composition
    expected(ImportOperations).foreach(command =>
      assertEquals(composition.listing.commands.filter(_.words == command.words), Vector(command))
    )
    ImportOperations.requirements.foreach(requirement =>
      assertEquals(
        composition.requirements.all.count(found =>
          found.id == requirement.id && found.permission == requirement.permission
        ),
        1
      )
    )
    val names = composition.tools.map(_.name)
    assertEquals(
      tools(ImportOperations),
      Vector(Operation.Id("media_providers"), Operation.Id("media_import"), Operation.Id("media_import_job"))
    )
    tools(ImportOperations).foreach(id => assertEquals(names.count(_ == id), 1))
    assertEquals(composition.jobKinds.entries.count(_.kind == MediaJobRunner.imports.kind), 1)

  test("the served media import routes list the registered collections and refuse an unknown one"):
    val loopback = Access.Written("127.0.0.0/8").network.getOrElse(fail("no network"))
    val composition = TestComposition(LibraryOracleServer.bundled, Vector(loopback), TestComposition.owner).composition
    val requests = Vector(
      ("GET", "/api/media/providers", ""),
      ("POST", "/api/media/import", """{"provider":"zq-missing","dryRun":true}"""),
      ("POST", "/api/media/import/job", """{"provider":"zq-missing","dryRun":true}""")
    )
    val answers = Scope.supervisedWith(composition) {
      val binding = summon[Scope].lendingWith(composition)(
        NettySyncServer(composition.options).host("127.0.0.1").port(0).addEndpoints(composition.served.toList).start()
      )
      val client = DefaultSyncBackend()
      try
        requests.map { (method, path, body) =>
          val response = basicRequest
            .method(Method(method), Uri.unsafeParse(s"http://127.0.0.1:${binding.port}$path"))
            .header("Content-Type", "application/json")
            .body(body)
            .send(client)
          (response.code.code, response.body.merge)
        }
      finally client.close()
    }
    assertEquals(answers.map(_._1), Vector(200, 400, 400))
    assert(answers(1)._2.contains("zq-missing"), answers(1)._2)
