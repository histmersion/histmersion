package com.histmersion
package plugins.media

import config.plugins.PluginsConfig
import plugin.api.{Http, Plugin}
import util.http.{Header, Http as Outbound, Response, Status, Url}
import util.plugins.{Keyring, PluginSet}
import util.plugins.guard.GrantedHttp
import util.storage.Content

import munit.FunSuite
import org.ekrich.config.ConfigFactory

import java.util.concurrent.atomic.AtomicReference

final class MediaGrantsSuite extends FunSuite:
  private val providers: Vector[(String, String)] = Vector(
    "wikidata" -> "www.wikidata.org",
    "depicts" -> "commons.wikimedia.org",
    "met" -> "images.metmuseum.org",
    "cleveland" -> "openaccess-cdn.clevelandart.org",
    "aic" -> "www.artic.edu",
    "loc" -> "tile.loc.gov",
    "pleiades" -> "upload.wikimedia.org",
    "opencontext" -> "storage.googleapis.com",
    "smithsonian" -> "ids.si.edu",
    "europeana" -> "api.europeana.eu"
  )

  providers.foreach { (id, host) =>
    test(s"$id grants its rendition host and refuses redirected and fixture hosts before sending"):
      val info = Plugin.Info(Plugin.Info.Id.of("media-" + id), Plugin.Info.Version("0.1.0"), Plugin.Spi.current)
      val grants = PluginsConfig.of(ConfigFactory.empty, Map.empty).grants(info, getClass.getClassLoader).toOption.get
      val requests = AtomicReference(Vector.empty[Url])
      val outbound = Outbound.scripted { request =>
        val _ = requests.updateAndGet(_ :+ request.url)
        Right(
          Response(
            Status(302),
            Vector(Header(Header.Name("location"), Header.Value("https://ungranted.example/rendition.jpg"))),
            Content.utf8("")
          )
        )
      }
      val keyring = Keyring(info.id)
      keyring.settle(PluginSet.empty)
      val http = GrantedHttp(grants, keyring, outbound)
      val initial = Http.Url.of(s"https://$host/rendition.jpg")
      assertEquals(http.get(initial, Vector.empty), Left(Plugin.Failure.Broken(Plugin.Failure.Breakage.Ungranted)))
      assertEquals(requests.get().size, 1)
      assertEquals(
        http.get(Http.Url("https://upload.example/picture.jpg"), Vector.empty),
        Left(Plugin.Failure.Broken(Plugin.Failure.Breakage.Ungranted))
      )
      assertEquals(requests.get().size, 1)
      assert(grants.roots.isEmpty && grants.tools.isEmpty)
      assert(grants.hosts.forall(!_.toString.contains("*")))
  }
