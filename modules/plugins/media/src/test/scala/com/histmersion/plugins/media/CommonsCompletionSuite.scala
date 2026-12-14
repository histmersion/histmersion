package com.histmersion
package plugins.media

import plugin.api.{Licence, MediaItem, MediaRendition, MediaRights, Registry}
import plugin.testkit.HttpMode
import util.http.{Response, Status, Url}
import util.storage.Content

import munit.FunSuite

final class CommonsCompletionSuite extends FunSuite:
  private val kit = MediaKit(getClass.getClassLoader)
  private val item = MediaItem(
    MediaItem.Key("File:A.jpg"),
    MediaItem.Title("A"),
    MediaItem.PageUrl("https://commons.wikimedia.org/wiki/File:A.jpg"),
    Some(MediaItem.ImageUrl("https://upload.wikimedia.org/display.jpg")),
    Right(MediaRights(Licence("CC0-1.0"), None, None, MediaRights.Credit("CC0, via Wikimedia Commons"))),
    rendition = Some(
      MediaRendition(
        MediaRendition.Mime("image/jpeg"),
        Some(MediaRendition.Width(1280)),
        Some(MediaRendition.Height(640))
      )
    )
  )
  private val url = Url(
    "https://commons.wikimedia.org/w/api.php?action=query&format=json&formatversion=2&prop=imageinfo&iiprop=url%7Csize%7Cmime&iiurlwidth=330&titles=File%3AA.jpg&maxlag=5"
  )

  Vector(false, true).foreach { available =>
    test(s"Commons completion preserves display metadata with thumbnail available=$available"):
      val thumb = if available then
        """, "thumburl":"https://upload.wikimedia.org/thumb.jpg","thumbwidth":330,"thumbheight":165"""
      else ""
      val body =
        s"""{"query":{"pages":[{"title":"File:A.jpg","imageinfo":[{"url":"https://upload.wikimedia.org/original.jpg","descriptionurl":"https://commons.wikimedia.org/wiki/File:A.jpg","mime":"image/jpeg","width":1000,"height":500$thumb}]}]}}"""
      val mode = HttpMode.Stub(Map(url -> Response(Status(200), Vector.empty, Content.utf8(body))))
      assertEquals(
        kit.run(id = "wikidata", mode = mode) { harness =>
          val completed = harness.completeMedia(Registry.Id("wikidata"), Vector(item)).toOption.get.items(item.key)
          assertEquals(completed.rights, item.rights)
          assertEquals(completed.imageUrl, item.imageUrl)
          assertEquals(completed.rendition.flatMap(_.width).map(_.plain), Some(1280))
          assertEquals(
            completed.thumbUrl.map(_.plain),
            Option.when(available)("https://upload.wikimedia.org/thumb.jpg")
          )
          assertEquals(completed.rendition.flatMap(_.thumbWidth).map(_.plain), Option.when(available)(330))
          assertEquals(completed.rendition.flatMap(_.thumbHeight).map(_.plain), Option.when(available)(165))
        },
        Right(())
      )
  }
