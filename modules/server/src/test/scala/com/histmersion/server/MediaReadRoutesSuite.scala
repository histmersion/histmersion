package com.histmersion
package server

import api.media.assets.Asset as WireAsset
import api.media.links.AssetLink
import api.media.pictures.Picture
import kernel.boundary.text.Show.shown
import util.runtime.Scope
import util.settings.Access

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec
import munit.FunSuite
import sttp.client4.{asByteArrayAlways, basicRequest, DefaultSyncBackend, SyncBackend}
import sttp.model.{Method, Uri}
import sttp.tapir.server.netty.NettyConfig
import sttp.tapir.server.netty.sync.NettySyncServer

import java.awt.Color
import java.awt.image.BufferedImage
import java.io.{ByteArrayInputStream, ByteArrayOutputStream}
import java.nio.charset.StandardCharsets.UTF_8
import java.security.MessageDigest
import java.util.{Base64, HexFormat}
import javax.imageio.ImageIO

final class MediaReadRoutesSuite extends FunSuite:
  import MediaReadRoutesSuite.*

  private def json[A](answer: Answer)(using codec: KindlingsJsonValueCodec[A]): A =
    assertEquals(answer.status, 200, answer.text)
    assertEquals(answer.header("Content-Type"), Some("application/json"))
    readFromString[A](answer.text)(using codec)

  private def problem(answer: Answer, status: Int, text: String): Unit =
    assertEquals(answer.status, status, answer.text)
    assertEquals(answer.header("Content-Type"), Some("application/json"))
    assert(answer.text.contains(s""""text":"$text""""), answer.text)

  private def everything(server: Server): Picture.Page = json[Picture.Page](server.get("/api/media?limit=100"))

  private def provider(picture: Picture): String = picture.provider.fold("source")(_.shown)
  private def licence(picture: Picture): String = picture.license.fold("none")(_.shown)

  test("the listing holds every distinct figure and the cover, retrieved pictures first, then figures by name"):
    scenario { server =>
      val all = everything(server)
      assertEquals(all.total.shown, "4")
      assertEquals(
        all.items.map(picture => (picture.name.shown, provider(picture), licence(picture))),
        Vector(
          ("cover-calibre-5.jpeg", "calibre", "none"),
          ("fig-a.png", "source", "none"),
          ("fig-b.png", "source", "CC-BY-4.0"),
          ("fig-c.jpg", "source", "CC0-1.0")
        )
      )
    }

  test("a page is the full listing's slice with the full total, an empty page none, and the next offset"):
    scenario { server =>
      val all = everything(server)
      for
        offset <- 0 to 5
        limit <- 1 to 5
      do
        val page = json[Picture.Page](server.get(s"/api/media?offset=$offset&limit=$limit"))
        val clue = s"offset $offset limit $limit"
        val slice = all.items.slice(offset, offset + limit)
        assertEquals(page.items, slice, clue)
        assertEquals(page.total.shown, if slice.isEmpty then "0" else all.total.shown, clue)
        assertEquals(page.offset.shown, offset.toString, clue)
        assertEquals(
          page.next.map(_.shown),
          Option.when(offset + limit < all.items.size)((offset + limit).toString),
          clue
        )
    }

  test("provider and licence filters select exactly the matching pictures in listing order"):
    scenario { server =>
      val all = everything(server).items
      Vector("source", "calibre", "unknown").foreach { asked =>
        val page = json[Picture.Page](server.get(s"/api/media?provider=$asked&limit=100"))
        assertEquals(page.items, all.filter(provider(_) == asked), asked)
        assertEquals(page.total.shown, page.items.size.toString, asked)
      }
      Vector("CC0-1.0", "CC-BY-4.0", "none", "unknown").foreach { asked =>
        val page = json[Picture.Page](server.get(s"/api/media?license=$asked&limit=100"))
        assertEquals(page.items, all.filter(licence(_) == asked), asked)
        assertEquals(page.total.shown, page.items.size.toString, asked)
      }
      val text = json[Picture.Page](server.get("/api/media?q=cover&limit=1"))
      assertEquals(text.items.map(_.name.shown), Vector("cover-calibre-5.jpeg"))
      assertEquals(text.total.shown, "1")
      assertEquals(json[Picture.Page](server.get("/api/media?place=zq_tell")).total.shown, "0")
    }

  test("facets count every listed picture by provider and licence, ties in code-point order"):
    scenario { server =>
      val all = everything(server).items
      def counted(key: Picture => String): Vector[(String, String)] =
        all
          .groupBy(key)
          .toVector
          .map((key, items) => (key, items.size))
          .sortBy((key, n) => (-n, key))
          .map((key, n) => (key, n.toString))
      val facets = json[Picture.Facets](server.get("/api/media/facets"))
      assertEquals(facets.providers.map(row => (row.key.shown, row.n.shown)), counted(provider))
      assertEquals(facets.licences.map(row => (row.key.shown, row.n.shown)), counted(licence))
      assertEquals(facets.licences.map(_.key.shown), Vector("none", "CC-BY-4.0", "CC0-1.0"))
      assert((facets.providers ++ facets.licences).forall(_.allowed.shown == "true"))
    }

  test("one picture reads as its listing entry; unknown and malformed references are not found"):
    scenario { server =>
      everything(server).items.foreach { picture =>
        assertEquals(json[Picture](server.get(s"/api/media/${picture.uid.shown}")), picture)
      }
      problem(
        server.get("/api/media/00000000-0000-0000-0000-000000000000"),
        404,
        "No picture '00000000-0000-0000-0000-000000000000'"
      )
      problem(server.get("/api/media/not-a-uid"), 404, "No picture 'not-a-uid'")
    }

  test("picture files serve the stored bytes and type; thumbnails fall back to them"):
    scenario { server =>
      val figures = json[Vector[WireAsset.Info]](server.get("/api/sources/zqfig2001_tell/assets"))
      everything(server).items.foreach { picture =>
        Vector(picture.fileUrl.shown, s"/media/${picture.uid.shown}/thumb").foreach { path =>
          val answer = server.get(path)
          assertEquals(answer.status, 200, path)
          assertEquals(answer.header("Content-Type"), Some(picture.mime.shown), path)
          assertEquals(answer.header("Cache-Control"), Some("public, max-age=86400"), path)
          assertEquals(answer.bytes.size.toString, picture.bytes.shown, path)
        }
        figures.find(_.name == picture.name).foreach { figure =>
          assertEquals(sha256(server.get(picture.fileUrl.shown).bytes), figure.sha256.shown, picture.name.shown)
        }
      }
      Vector("file", "thumb").foreach { part =>
        assertEquals(server.get(s"/api/media/${everything(server).items.head.uid.shown}/$part").status, 404)
        assertEquals(server.get(s"/media/00000000-0000-0000-0000-000000000000/$part").status, 404)
      }
    }

  test("located pictures are the listed ones with a point, narrowed by kind, provider, licence and window"):
    scenario { server =>
      val all = everything(server).items
      val located = json[Vector[Picture.Geo]](server.get("/api/media-geo"))
      assertEquals(located.map(_.assetName.shown), Vector("fig-a.png", "fig-c.jpg"))
      assertEquals(located.map(_.periodStart.map(_.shown)), Vector(Some("-1600"), Some("-1400")))
      located.foreach { geo =>
        val listed = all.find(_.uid == geo.uid).getOrElse(fail(s"located picture ${geo.uid.shown} is not listed"))
        assertEquals(
          (geo.assetName, geo.kind, geo.caption, geo.license),
          (listed.name, listed.kind, listed.caption, listed.license)
        )
        assertEquals(geo.fileUrl, Some(listed.fileUrl))
      }
      geoWindows.foreach { (query, expected) =>
        assertEquals(
          json[Vector[Picture.Geo]](server.get(s"/api/media-geo?$query")).map(_.assetName.shown).sorted,
          expected,
          query
        )
      }
    }

  test("media tiles hold exactly the located pictures their filter selects, with stable validators"):
    scenario { server =>
      val located = json[Vector[Picture.Geo]](server.get("/api/media-geo"))
      val names = located.map(geo => geo.uid.shown -> geo.assetName.shown).toMap
      ("" +: geoWindows.map(_._1)).foreach { query =>
        val expected = json[Vector[Picture.Geo]](server.get(s"/api/media-geo?$query")).map(_.assetName.shown).sorted
        val held = Vector("8/152/96", "8/153/97").flatMap { tile =>
          val answer = server.get(s"/api/tiles/media/$tile?$query")
          assertEquals(answer.status, 200, s"$tile?$query")
          assertEquals(answer.header("Content-Type"), Some("application/vnd.mapbox-vector-tile"))
          assertEquals(answer.header("Cache-Control"), Some("no-cache"))
          assertEquals(server.get(s"/api/tiles/media/$tile?$query").header("ETag"), answer.header("ETag"))
          tileUids(answer.bytes).map(uid => names.getOrElse(uid, fail(s"unknown tile picture $uid")))
        }
        assertEquals(held.sorted, expected, query)
        val world = server.get(s"/api/tiles/media/0/0/0?$query")
        assertEquals(world.status, 200)
        assertEquals(world.bytes.isEmpty, expected.isEmpty, query)
      }
      assertNotEquals(
        server.get("/api/tiles/media/8/152/96").header("ETag"),
        server.get("/api/tiles/media/8/153/97").header("ETag")
      )
      Vector("", "?kind=plan", "?license=none").foreach { query =>
        val refused = server.get(s"/api/tiles/media/12/2441/1550$query")
        assertEquals(refused.status, 400)
        assert(refused.text.contains(""""ZoomWithin""""), refused.text)
        assert(refused.text.contains("tile zoom 12 must be between 0 and 11"), refused.text)
      }
    }

  test("a source's figures list by name with their digests and read back as their details"):
    scenario { server =>
      val figures = json[Vector[WireAsset.Info]](server.get("/api/sources/zqfig2001_tell/assets"))
      assertEquals(figures.map(_.name.shown), Vector("fig-a.png", "fig-b.png", "fig-c.jpg"))
      assertEquals(
        figures.map(figure => (figure.width.map(_.shown), figure.height.map(_.shown))),
        Vector((Some("64"), Some("48")), (Some("8"), Some("8")), (Some("120"), Some("90")))
      )
      figures.foreach { figure =>
        val detail = json[WireAsset](server.get(s"/api/sources/zqfig2001_tell/assets/${figure.name.shown}/detail"))
        assertEquals(
          (detail.name, detail.mime, detail.bytes, detail.sha256, detail.width, detail.height),
          (figure.name, figure.mime, figure.bytes, figure.sha256, figure.width, figure.height)
        )
        val original = server.get(s"/source/zqfig2001_tell/assets/${figure.name.shown}")
        assertEquals(original.status, 200)
        assertEquals(original.header("Content-Type"), Some(figure.mime.shown))
        assertEquals(original.header("Cache-Control"), Some("public, max-age=31536000, immutable"))
        assertEquals(sha256(original.bytes), figure.sha256.shown)
      }
      val plan = json[WireAsset](server.get("/api/sources/zqfig2001_tell/assets/fig-a.png/detail"))
      assertEquals(
        (
          plan.kind.map(_.toString),
          plan.caption.map(_.shown),
          plan.periodStart.map(_.shown),
          plan.periodEnd.map(_.shown)
        ),
        (Some("Plan"), Some("The plan of Zqtell"), Some("-1600"), Some("-1200"))
      )
      assertEquals(json[Vector[WireAsset.Info]](server.get("/api/sources/zqnone1900_x/assets")), Vector.empty)
      problem(
        server.get("/api/sources/zqfig2001_tell/assets/nope.png/detail"),
        404,
        "No asset 'zqfig2001_tell/nope.png'"
      )
      problem(
        server.get("/source/zqfig2001_tell/assets/fig-a-again.png"),
        404,
        "No asset 'fig-a-again.png' for 'zqfig2001_tell'"
      )
    }

  test("IIIF info describes the stored size and refuses unknown figures and unsupported requests"):
    scenario { server =>
      val figures = json[Vector[WireAsset.Info]](server.get("/api/sources/zqfig2001_tell/assets"))
      figures.foreach { figure =>
        val info = server.get(s"/iiif/zqfig2001_tell/${figure.name.shown}/info.json")
        assertEquals(info.status, 200)
        Vector("width" -> figure.width.map(_.shown), "height" -> figure.height.map(_.shown)).foreach { (field, size) =>
          assert(size.exists(stored => info.text.contains(s""""$field":$stored""")), info.text)
        }
      }
      problem(
        server.get("/iiif/zqfig2001_tell/nope.png/info.json"),
        404,
        "no asset name 'zqfig2001_tell/nope.png'"
      )
      val size = "'full' is not an IIIF size (e.g. max, 300,, ,200, 300,200, !300,200)"
      problem(server.get("/iiif/zqfig2001_tell/fig-a.png/0,0,10,10/full/0/default.png"), 400, size)
      problem(server.get("/iiif/zqfig2001_tell/fig-a.png/full/full/90/default.jpg"), 400, size)
      problem(
        server.get("/iiif/zqfig2001_tell/fig-a.png/full/90,/0/default.tiff"),
        400,
        "'tiff' is not an IIIF format (e.g. jpg, png)"
      )
      problem(
        server.get("/iiif/zqfig2001_tell/fig-a.png/nonsense/full/0/default.jpg"),
        400,
        "'nonsense' is not an IIIF region (e.g. full, 10,20,300,400)"
      )
      val scaled = server.get("/iiif/zqfig2001_tell/fig-c.jpg/full/60,/0/default.jpg")
      assertEquals(scaled.status, 200)
      assertEquals(scaled.header("Content-Type"), Some("image/jpeg"))
      val decoded = ImageIO.read(ByteArrayInputStream(scaled.bytes.toArray))
      assertEquals((decoded.getWidth, decoded.getHeight), (60, 45))
    }

  test("MCP media tools read the figures and links REST reads and answer a missing target as a tool error"):
    scenario { server =>
      val figures = json[Vector[WireAsset.Info]](server.get("/api/sources/zqfig2001_tell/assets"))
      val listed = server.tool(name = "assets", arguments = """{"citekey":"zqfig2001_tell"}""")
      assert(listed.text.contains(s"### ${figures.size} asset(s)"), listed.text)
      figures.foreach(figure => assert(listed.text.contains(s"| ${figure.name.shown} |"), listed.text))
      val none = server.tool(name = "assets", arguments = """{"citekey":"zqnone1900_x"}""")
      assert(none.text.contains("### 0 asset(s) · zqnone1900_x"), none.text)
      val links = server.get("/api/asset-links").text
      val places = server.get("/api/asset-links?target_type=place").text
      Vector(("{}", links), ("""{"targetType":"place"}""", places)).foreach { (arguments, rest) =>
        val total = readFromString[AssetLink.Page](rest).total.shown
        val answer = server.tool(name = "asset_links", arguments = arguments)
        assert(answer.text.contains(s"### $total link(s)"), answer.text)
        assert(answer.text.contains(""""isError":false"""), answer.text)
      }
      Vector(
        (
          "patch_asset",
          """{"citekey":"zqfig2001_tell","name":"nope.png","body":{"revision":1}}""",
          "No asset 'zqfig2001_tell/nope.png'"
        ),
        ("delete_asset_link", """{"id":999}""", "No asset link #999")
      ).foreach { (name, arguments, text) =>
        val refused = server.tool(name = name, arguments = arguments)
        assertEquals(refused.status, 200)
        assert(refused.text.contains(""""isError":true"""), refused.text)
        assert(refused.text.contains(text), refused.text)
      }
      assertEquals(server.get("/api/asset-links").text, links)
    }

  test("a source's cover is its card illustration, a source without one has none, and figures keep their Markdown"):
    scenario { server =>
      def card(path: String): Json =
        val answer = server.get(path)
        assertEquals(answer.status, 200, path)
        readFromString[Json](answer.text)(using JsonCodec.jsonValueCodec)
      def field(value: Json, name: String): Json = value.asObject.flatMap(_(name)).getOrElse(fail(s"no $name"))
      def text(value: Json, name: String): Option[String] = field(value, name).asString
      val cover = everything(server).items.find(provider(_) == "calibre").getOrElse(fail("no cover"))
      val illustration = field(card("/api/sources/zqbook1999_ships"), "illustration")
      assertEquals(text(illustration, "uid"), Some(cover.uid.shown))
      assertEquals(text(illustration, "role"), Some("cover"))
      assertEquals(text(illustration, "url"), Some(s"/media/${cover.uid.shown}/thumb"))
      assertEquals(text(illustration, "credit"), cover.credit.map(_.shown))
      val figures = card("/api/sources/zqfig2001_tell")
      assertEquals(field(figures, "illustration"), Json.Null)
      assertEquals(text(field(figures, "source"), "ocrMarkdown"), Some(figuresBody))
      val page = server.get("/source/zqfig2001_tell?full=true")
      assertEquals(page.status, 200)
      Vector("fig-a.png", "fig-c.jpg").foreach { name =>
        assert(page.text.contains(s"/source/zqfig2001_tell/assets/$name"), page.text)
      }
    }

  test("a picture bookmark reads back with the picture's caption as its title"):
    scenario { server =>
      val bookmarks = server.get("/api/bookmarks")
      assertEquals(bookmarks.status, 200)
      val cove = everything(server).items.find(_.name.shown == "fig-c.jpg").getOrElse(fail("no cove"))
      assert(bookmarks.text.contains(s""""kind":"picture","id":"${cove.uid.shown}""""), bookmarks.text)
      assert(bookmarks.text.contains(""""title":"The cove""""), bookmarks.text)
    }

object MediaReadRoutesSuite:
  final case class Answer(status: Int, headers: Vector[(String, String)], bytes: Vector[Byte]):
    def text: String = String(bytes.toArray, UTF_8)
    def header(name: String): Option[String] = headers.collectFirst {
      case (key, value) if key.equalsIgnoreCase(name) => value
    }

  final class Server(client: SyncBackend, port: Int):
    def send(method: String, path: String, contentType: String, body: Array[Byte]): Answer =
      val response = basicRequest
        .method(Method.unsafeApply(method), Uri.unsafeParse(s"http://127.0.0.1:$port$path"))
        .contentType(contentType)
        .body(body)
        .response(asByteArrayAlways)
        .send(client)
      Answer(
        response.code.code,
        response.headers.map(header => header.name -> header.value).toVector,
        response.body.toVector
      )
    def tool(name: String, arguments: String): Answer =
      val call = s"""{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"$name","arguments":$arguments}}"""
      val response = basicRequest
        .post(Uri.unsafeParse(s"http://127.0.0.1:$port/mcp"))
        .contentType("application/json")
        .header("Accept", "application/json, text/event-stream")
        .body(call)
        .response(asByteArrayAlways)
        .send(client)
      Answer(
        response.code.code,
        response.headers.map(header => header.name -> header.value).toVector,
        response.body.toVector
      )
    def get(path: String): Answer =
      send(method = "GET", path = path, contentType = "application/json", body = Array.emptyByteArray)
    def written(method: String, path: String, body: String, contentType: String = "application/json"): Answer =
      val answer = send(method = method, path = path, contentType = contentType, body = body.getBytes(UTF_8))
      assert(answer.status == 200, s"$method $path answered ${answer.status}: ${answer.text}")
      answer

  def geoWindows: Vector[(String, Vector[String])] = Vector(
    "kind=plan" -> Vector("fig-a.png"),
    "kind=photo" -> Vector("fig-c.jpg"),
    "provider=source" -> Vector("fig-a.png", "fig-c.jpg"),
    "provider=calibre" -> Vector.empty,
    "license=CC0-1.0" -> Vector("fig-c.jpg"),
    "license=none" -> Vector("fig-a.png"),
    "license=CC-BY-4.0" -> Vector.empty,
    "provider=source&license=CC0-1.0" -> Vector("fig-c.jpg"),
    "from=-1350&to=-1320" -> Vector("fig-a.png", "fig-c.jpg"),
    "from=-1250&to=-1220" -> Vector("fig-a.png"),
    "from=-1700&to=-1650" -> Vector.empty
  )

  def sha256(bytes: Vector[Byte]): String =
    HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes.toArray))

  def tileUids(bytes: Vector[Byte]): Vector[String] =
    if bytes.isEmpty then Vector.empty
    else
      CapturedTileOrder
        .decoded(bytes)
        .layers
        .flatMap(_.features)
        .flatMap(_.properties.collectFirst {
          case (key, Vector(CapturedTileOrder.Field(1, 2, value))) if String(key.toArray, UTF_8) == "uid" =>
            String(value.toArray, UTF_8)
        })

  private def picture(width: Int, height: Int, format: String, colour: Color): Array[Byte] =
    val image = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
    val drawing = image.createGraphics()
    drawing.setColor(colour)
    drawing.fillRect(0, 0, width / 2, height / 2)
    drawing.dispose()
    val encoded = ByteArrayOutputStream()
    assert(ImageIO.write(image, format, encoded), s"no $format writer")
    encoded.toByteArray

  private def base64(bytes: Array[Byte]): String = Base64.getEncoder.encodeToString(bytes)

  private def plan: Array[Byte] = picture(width = 64, height = 48, format = "png", colour = Color.RED)
  private def small: Array[Byte] = picture(width = 8, height = 8, format = "png", colour = Color.BLUE)
  private def cove: Array[Byte] = picture(width = 120, height = 90, format = "jpg", colour = Color.GREEN)
  private def cover: Array[Byte] = picture(width = 40, height = 60, format = "jpg", colour = Color.ORANGE)

  private def places: String =
    """{"type":"FeatureCollection","features":[
      |{"@id":"zq_tell","type":"Feature","properties":{"title":"Zqtell"},
      | "when":{"timespans":[{"start":{"in":"-1650"},"end":{"in":"-1180"}}]},
      | "geometry":{"type":"Point","coordinates":[34.6,40.0]}},
      |{"@id":"zq_cove","type":"Feature","properties":{"title":"Zqcove"},
      | "geometry":{"type":"Point","coordinates":[35.5,39.2]}}
      |]}""".stripMargin

  def figuresBody: String =
    "# Zqtell\n\nThe tell is shown in ![the plan](assets/fig-a.png).\nThe cove is ![a photograph](assets/fig-c.jpg).\n"

  private def figuresSource: String =
    """{"title":"Zqtell excavated","authors":["Doe, Jane"],"year":2001,"topics":["bronze age"],"regions":["Zqland"],""" +
      """"body":"# Zqtell\n\nThe tell is shown in ![the plan](assets/fig-a.png).\nThe cove is ![a photograph](assets/fig-c.jpg).\n",""" +
      """"findings":[{"claim":"the tell was settled","region":"Zqland","lon":34.6,"lat":40.0,"periodStart":-1600,"periodEnd":-1200,"confidence":"high"},""" +
      """{"claim":"the cove","region":"Zqland","lon":35.5,"lat":39.2,"periodStart":-1400,"periodEnd":-1300,"confidence":"high"}]}"""

  private def upload: String =
    Vector(
      ("fig-a.png", "image/png", plan),
      ("fig-b.png", "image/png", small),
      ("fig-c.jpg", "image/jpeg", cove),
      ("fig-a-again.png", "image/png", plan)
    ).map((name, mime, bytes) => s"""{"name":"$name","mime":"$mime","base64":"${base64(bytes)}"}""")
      .mkString("[", ",", "]")

  private def links: Vector[String] = Vector(
    """{"citekey":"zqfig2001_tell","assetName":"fig-a.png","relation":"depicts","targetType":"place","targetId":"zq_tell","xywh":"0,0,32,24"}""",
    """{"citekey":"zqfig2001_tell","assetName":"fig-a.png","relation":"illustrates","targetType":"event","targetId":"zq_siege","notes":"the siege"}""",
    """{"citekey":"zqfig2001_tell","assetName":"fig-c.jpg","relation":"page_of","targetType":"source","targetId":"zqbook1999_ships"}""",
    """{"citekey":"zqfig2001_tell","assetName":"fig-b.png","relation":"depicts","targetType":"place","targetId":"zq_cove"}"""
  )

  private def patched(server: Server, figure: String, fields: String): Unit =
    val path = s"/api/sources/zqfig2001_tell/assets/$figure"
    val revision = readFromString[WireAsset](server.get(s"$path/detail").text).revision.shown
    val _ = server.written(method = "PATCH", path = path, body = s"""{"revision":$revision,$fields}""")

  private def seeded(server: Server): Unit =
    val _ = server.written(
      method = "POST",
      path = "/api/places/import?kind=site",
      body = places,
      contentType = "text/plain"
    )
    val _ = server.written(method = "PUT", path = "/api/sources/zqfig2001_tell", body = figuresSource)
    val _ = server.written(
      method = "PUT",
      path = "/api/sources/zqbook1999_ships",
      body =
        """{"title":"Zq ships","authors":["Doe, Jane"],"year":1999,"body":"# Ships\n\nNo figures.\n","findings":[]}"""
    )
    val stored = server.written(method = "POST", path = "/api/sources/zqfig2001_tell/assets", body = upload)
    assert(stored.text.contains(""""stored":3"""), stored.text)
    patched(
      server,
      figure = "fig-a.png",
      fields = """"kind":"plan","caption":"The plan of Zqtell","lat":40.0,"lon":34.6,"periodStart":-1600"""
    )
    patched(server, figure = "fig-a.png", fields = """"periodEnd":-1200""")
    patched(server, figure = "fig-b.png", fields = """"license":"CC-BY-4.0"""")
    patched(
      server,
      figure = "fig-c.jpg",
      fields =
        """"kind":"photo","caption":"The cove","license":"CC0-1.0","lat":39.2,"lon":35.5,"periodStart":-1400,"periodEnd":-1300"""
    )
    links.foreach(link => server.written(method = "POST", path = "/api/asset-links", body = link))
    val covered = server.send(
      method = "PUT",
      path = "/api/media/sources/zqbook1999_ships/cover?key=5",
      contentType = "application/octet-stream",
      body = cover
    )
    assert(covered.status == 200, covered.text)
    val all = readFromString[Picture.Page](server.get("/api/media?limit=100").text)
    val uid = all.items.find(_.name.shown == "fig-c.jpg").map(_.uid.shown).getOrElse(throw AssertionError("no cove"))
    val _ = server.written(
      method = "POST",
      path = "/api/bookmarks",
      body = s"""{"target":{"kind":"picture","id":"$uid"}}"""
    )

  def scenario[A](use: Server -> A): A =
    val loopback = Access.Written("127.0.0.0/8").network.getOrElse(throw AssertionError("no network"))
    val composition = TestComposition(LibraryOracleServer.bundled, Vector(loopback), TestComposition.owner).composition
    Scope.supervisedWith(composition) {
      val binding = summon[Scope].lendingWith(composition)(
        NettySyncServer(composition.options, NettyConfig.default.eventLoopConfig(NettyConfig.EventLoopConfig.nio))
          .host("127.0.0.1")
          .port(0)
          .addEndpoints((composition.served ++ composition.pages.endpoints).toList)
          .start()
      )
      val client = DefaultSyncBackend()
      try
        val server = Server(client, binding.port)
        seeded(server)
        use(server)
      finally client.close()
    }
