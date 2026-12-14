package com.histmersion
package server

import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.media.assets.Name
import domain.media.links.AssetLink
import kernel.boundary.json.Uuid
import kernel.boundary.text.Show.shown
import util.runtime.Scope
import util.settings.{Access, Roles}

import munit.FunSuite
import sttp.client4.{basicRequest, DefaultSyncBackend}
import sttp.model.{Method, Uri}
import sttp.tapir.server.netty.sync.NettySyncServer

final class AssetLinkRoutesSuite extends FunSuite:
  final private case class Request(method: String, path: String, body: String)
  final private case class Result(responses: Vector[(Int, String)], links: Vector[Vector[AssetLink]])

  private def create: String =
    """{"citekey":"zqfig2001_tell","assetName":"a.png","relation":"depicts","targetType":"place","targetId":"missing_place"}"""

  private def call(name: String, arguments: String): Request = Request(
    method = "POST",
    path = "/mcp",
    body = s"""{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"$name","arguments":$arguments}}"""
  )

  private def answered(role: Roles.Name, requests: Vector[Request]): Result =
    val loopback = Access.Written("127.0.0.0/8").network.getOrElse(fail("no network"))
    val composition = TestComposition(LibraryOracleServer.bundled, Vector(loopback), role).composition
    given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
    given Granted.MediaWrite = Granted.MediaWrite(Principal.Local)
    val creator = Creator.Unattributed(Creator.Surface.Rest)
    val _ = composition.sources
      .put(AssetServiceContract.key, AssetServiceContract.written, creator)
      .getOrElse(fail("no source"))
    val _ = composition.assets
      .addFigures(AssetServiceContract.source, Vector(AssetServiceContract.figure(Name("a.png"), 1)), creator)
      .getOrElse(fail("no figure"))
    val figure =
      composition.assets.detail(AssetServiceContract.source, Name("a.png")).getOrElse(fail("no figure metadata"))
    val _ = composition.assets
      .patch(
        AssetServiceContract.source,
        Name("a.png"),
        AssetServiceContract.patch(figure, start = None, end = None),
        creator
      )
      .getOrElse(fail("no picture caption"))
    val uid = Uuid.written(figure.uid).shown
    Scope.supervisedWith(composition) {
      val binding = summon[Scope].lendingWith(composition)(
        NettySyncServer(composition.options).host("127.0.0.1").port(0).addEndpoints(composition.served.toList).start()
      )
      val client = DefaultSyncBackend()
      try
        val answers = requests.map { request =>
          val response = basicRequest
            .method(Method(request.method), Uri.unsafeParse(s"http://127.0.0.1:${binding.port}${request.path}"))
            .header("Content-Type", "application/json")
            .header("Accept", "application/json, text/event-stream")
            .body(request.body.replace("{uid}", uid))
            .send(client)
          val links = composition.assetLinks.list(AssetLink.Query.all).getOrElse(fail("link listing failed"))
          ((response.code.code, response.body.merge), links)
        }
        Result(answers.map(_._1), answers.map(_._2))
      finally client.close()
    }

  test("HTTP link CRUD is idempotent and refuses missing figures, unknown relations and repeated deletion"):
    val result = answered(
      TestComposition.owner,
      Vector(
        Request(method = "POST", path = "/api/asset-links", body = create),
        Request(method = "GET", path = "/api/asset-links?target_type=place&target_id=missing_place", body = ""),
        Request(method = "POST", path = "/api/asset-links", body = create),
        Request(method = "POST", path = "/api/asset-links", body = create.replace("depicts", "unknown")),
        Request(method = "POST", path = "/api/asset-links", body = create.replace("a.png", "absent.png")),
        Request(method = "DELETE", path = "/api/asset-links/1", body = ""),
        Request(method = "DELETE", path = "/api/asset-links/1", body = ""),
        Request(method = "GET", path = "/api/asset-links", body = "")
      )
    )
    assertEquals(result.responses.map(_._1), Vector(200, 200, 200, 400, 404, 200, 404, 200))
    assertEquals(result.responses(0)._2, result.responses(2)._2)
    assert(result.responses(4)._2.contains("No asset 'zqfig2001_tell/absent.png'"))
    assert(result.responses(6)._2.contains("No asset link #1"))
    assertEquals(result.links.take(5).map(_.size), Vector.fill(5)(1))
    assertEquals(result.links.last, Vector.empty)

  test("MCP creation keeps its actual surface and camel-case filters reach the same link service"):
    val result = answered(
      TestComposition.owner,
      Vector(
        call(name = "create_asset_link", arguments = s"""{"body":$create}"""),
        call(name = "asset_links", arguments = """{"targetType":"place","targetId":"missing_place"}"""),
        call(name = "asset_links", arguments = """{"targetType":"event","targetId":"missing_event"}"""),
        call(name = "delete_asset_link", arguments = """{"id":1}""")
      )
    )
    assertEquals(result.responses.map(_._1), Vector(200, 200, 200, 200))
    assertEquals(result.links.head.size, 1)
    assertEquals(result.links.head.head.prepared.provenance.creator, Creator.Unattributed(Creator.Surface.Mcp))
    assert(result.responses(1)._2.contains("1 link(s)"), result.responses(1)._2)
    assert(result.responses(1)._2.contains("**depicts** place:missing_place"), result.responses(1)._2)
    assert(result.responses(2)._2.contains("_No asset links._"), result.responses(2)._2)
    assert(result.responses(3)._2.contains("Deleted asset link #1."), result.responses(3)._2)
    assertEquals(result.links.last, Vector.empty)

  test("blank and padded source filters retain an empty page while other blank filters are absent"):
    val result = answered(
      TestComposition.owner,
      Vector(
        Request(method = "POST", path = "/api/asset-links", body = create),
        Request(method = "GET", path = "/api/asset-links?citekey=%20", body = ""),
        Request(method = "GET", path = "/api/asset-links?citekey=%20zqfig2001_tell%20", body = ""),
        Request(method = "GET", path = "/api/asset-links?asset=%20&target_type=%20&target_id=%20", body = ""),
        call(name = "asset_links", arguments = """{"citekey":" "}""")
      )
    )
    assertEquals(result.responses.map(_._1), Vector.fill(5)(200))
    result.responses.slice(1, 3).foreach(response => assert(response._2.contains("\"links\":[]"), response._2))
    assert(result.responses(3)._2.contains("\"total\":1"), result.responses(3)._2)
    assert(result.responses(4)._2.contains("_No asset links._"), result.responses(4)._2)

  test("link reads and writes require their media permissions"):
    val result = answered(
      TestComposition.researcher,
      Vector(
        Request(method = "GET", path = "/api/asset-links", body = ""),
        Request(method = "POST", path = "/api/asset-links", body = create),
        Request(method = "DELETE", path = "/api/asset-links/1", body = "")
      )
    )
    assertEquals(result.responses.map(_._1), Vector(403, 403, 403))
    assert(result.links.forall(_.isEmpty))

  test("the actual personal registry admits and reads a picture bookmark across source deletion"):
    val result = answered(
      TestComposition.owner,
      Vector(
        Request(method = "POST", path = "/api/bookmarks", body = """{"target":{"kind":"picture","id":"{uid}"}}"""),
        Request(method = "GET", path = "/api/bookmarks?kind=picture", body = ""),
        Request(method = "POST", path = "/api/sources/zqfig2001_tell/delete", body = """{"apply":true}"""),
        Request(method = "GET", path = "/api/bookmarks?kind=picture", body = "")
      )
    )
    assertEquals(result.responses.map(_._1), Vector(200, 200, 200, 200))
    assert(result.responses(1)._2.contains("A plan"), result.responses(1)._2)
    assert(result.responses.last._2.contains("\"kind\":\"picture\""), result.responses.last._2)
