package com.histmersion
package server

import api.media.assets.Asset as WireAsset
import api.media.pictures.Picture
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.library.Citekey
import domain.library.sources.Source
import domain.media.assets.{Asset, AssetService, Bytes, Mime, Name, NewFigure}
import kernel.boundary.text.Show.shown
import util.identity.Ids
import util.runtime.Scope
import util.settings.{Access, Roles}

import munit.FunSuite
import sttp.client4.{asByteArrayAlways, basicRequest, DefaultSyncBackend}
import sttp.model.Uri
import sttp.tapir.server.netty.sync.NettySyncServer

import java.util.Random

final class PictureRoutesSuite extends FunSuite:
  private def answered(
      role: Roles.Name,
      paths: Vector[String]
  ): Vector[(Int, Vector[Byte], Option[String], Option[String])] =
    val loopback = Access.Written("127.0.0.0/8").network.getOrElse(fail("no network"))
    val fixture = TestLibraryComposition.Boot(TestLibraryDefaults.bundled, Vector(loopback), role)
    val composition = fixture.composition
    val key = Citekey("picture2026")
    val source = Asset.Source("picture2026")
    given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
    given Granted.MediaWrite = Granted.MediaWrite(Principal.Local)
    val creator = Creator.Unattributed(Creator.Surface.Rest)
    val _ = composition.sources
      .put(key, AssetServiceContract.written, creator)
      .fold(problems => fail(problems.toString), identity)
    val assets = AssetService.InMemory(
      fixture.library,
      Source.Media(),
      AssetService.Site(
        TestLibraryDefaults.clock,
        Ids(TestLibraryDefaults.clock, Random(71)),
        TestLibraryDefaults.origin
      )
    )
    val figure = NewFigure(Name("figure.png"), Mime("image/png"), Bytes.from(Vector[Byte](1, 2, 3)), None, None)
    val _ = assets.addFigures(source, Vector(figure), creator).fold(problems => fail(problems.toString), identity)
    val stored = assets.detail(source, figure.name).fold(problems => fail(problems.toString), identity)
    val uid = WireAsset.Uid.lift.carried(stored.uid)
    val file = Picture.Url.file(uid)
    val thumbnail = Picture.Url.thumbnail(uid)
    val expanded =
      paths.map(_.replace("{file}", file.shown).replace("{thumb}", thumbnail.shown).replace("{uid}", uid.shown))
    val server = NettySyncServer(composition.options).host("127.0.0.1").port(0).addEndpoints(composition.served.toList)
    Scope.supervisedWith(composition) {
      val binding = summon[Scope].lendingWith(composition)(server.start())
      val client = DefaultSyncBackend()
      try
        expanded.map { path =>
          val response = basicRequest
            .get(Uri.unsafeParse(s"http://127.0.0.1:${binding.port}$path"))
            .response(asByteArrayAlways)
            .send(client)
          (response.code.code, response.body.toVector, response.contentType, response.header("Cache-Control"))
        }
      finally client.close()
    }

  test("picture metadata, pages and facets retain master field names and expose real binary URLs"):
    val responses = answered(
      TestLibraryDefaults.owner,
      Vector(
        "/api/media",
        "/api/media/{uid}",
        "/api/media/facets",
        "/api/media-geo",
        "{file}",
        "{thumb}",
        "/api/media/{uid}/file"
      )
    )
    assertEquals(responses.map(_._1), Vector(200, 200, 200, 200, 200, 200, 404))
    val text = responses.take(4).map(row => ByteFixture.text(row._2))
    assert(text(0).contains("\"total\":1"), text(0))
    assert(text(0).contains("\"next\":null"), text(0))
    assert(text(1).contains("\"revision\":"), text(1))
    assert(text(1).contains("\"thumbUrl\":null"), text(1))
    assert(text(2).contains("\"licences\""), text(2))
    assertEquals(responses(4)._2, Vector[Byte](1, 2, 3))
    assertEquals(responses(5)._2, responses(4)._2)
    assertEquals(responses(4)._3, Some("image/png"))
    assertEquals(responses(5)._3, Some("image/png"))
    assertEquals(responses(4)._4, Some("public, max-age=86400"))
    assertEquals(responses(5)._4, responses(4)._4)

  test("all picture routes require media.read, including binary reads"):
    val responses = answered(
      TestLibraryDefaults.researcher,
      Vector("/api/media", "/api/media/{uid}", "/api/media/facets", "/api/media-geo", "{file}", "{thumb}")
    )
    assertEquals(responses.map(_._1), Vector.fill(6)(403))

  test("blank filters and negative offsets preserve the legacy unfiltered first page"):
    val responses =
      answered(
        TestLibraryDefaults.owner,
        Vector("/api/media?provider=%20&license=%20&place=%20&event=%20&q=%20&offset=-1")
      )
    assertEquals(responses.head._1, 200)
    val text = ByteFixture.text(responses.head._2)
    assert(text.contains("\"total\":1"), text)
    assert(text.contains("\"offset\":0"), text)

  test("the picture list declares its title filter: a blank one keeps the page, an unmatched one empties it"):
    val responses =
      answered(TestLibraryDefaults.owner, Vector("/api/media?title=%20", "/api/media?title=no-such-picture-title"))
    assertEquals(responses.map(_._1), Vector(200, 200))
    assert(ByteFixture.text(responses(0)._2).contains("\"total\":1"))
    assert(ByteFixture.text(responses(1)._2).contains("\"total\":0"))

  test("malformed and missing picture identities remain not found"):
    val responses = answered(
      TestLibraryDefaults.owner,
      Vector(
        "/api/media/not-a-uid",
        "/media/not-a-uid/file",
        "/media/not-a-uid/thumb",
        "/api/media/1-1-1-1-1",
        "/api/media/00000000-0000-0000-0000-000000000000"
      )
    )
    assertEquals(responses.map(_._1), Vector.fill(5)(404))

  test("an empty wire page retains master's zero total and the requested offset"):
    val responses = answered(TestLibraryDefaults.owner, Vector("/api/media?offset=5"))
    assertEquals(responses.head._1, 200)
    val text = ByteFixture.text(responses.head._2)
    assert(text.contains("\"items\":[]"), text)
    assert(text.contains("\"total\":0"), text)
    assert(text.contains("\"offset\":5"), text)
    assert(text.contains("\"next\":null"), text)
