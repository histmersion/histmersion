package com.histmersion
package domain.media.imports

import domain.kernel.problem.Problems
import domain.media.assets.{Asset, Bytes, Mime, Name, NewFigure}
import plugin.api.{
  Http,
  Licence,
  MediaCollection,
  MediaItem,
  MediaMatchRule,
  MediaPlace,
  MediaRendition,
  MediaRights,
  Plugin,
  Registry,
  Text
}
import util.nonempty.NonEmptyVector
import util.plugins.{ProviderCalled, Staged}
import util.plugins.guard.Guarded

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.{Clock, Duration, Instant, ZoneOffset}
import java.util.concurrent.atomic.AtomicInteger

final class PluginRenditionsSuite extends FunSuite:
  private enum Conversion derives CanEqual:
    case Working, Failed
  private val key = Asset.Key("picture")
  private val item = MediaItem(
    MediaItem.Key("picture"),
    MediaItem.Title("Vase / à Rome"),
    MediaItem.PageUrl("https://example.test/record"),
    Some(MediaItem.ImageUrl("https://example.test/image")),
    Right(MediaRights(Licence("cc0"), None, None, MediaRights.Credit("Museum")))
  )
  private val bytes: Vector[Byte] = Vector[Byte](1, 2, 3)
  private val thumbnail = NewFigure(Name("thumb.png"), Mime("image/png"), Bytes.from(Vector[Byte](4, 5)), None, None)

  private def run(
      record: MediaItem = item,
      mime: Http.Header.Value.Text = Http.Header.Value.Text("IMAGE/PNG; charset=binary"),
      limit: PluginRenditions.Limit = PluginRenditions.Limit(3L),
      fallback: PluginRenditions.Fallback = PluginRenditions.Fallback.Converter,
      brokenThumbnail: Boolean = false,
      conversion: Conversion = Conversion.Working,
      rule: MediaMatchRule = MediaMatchRule.Museum
  )(check: (Either[Problems, CollectionImport.Downloaded], Int, Int) => Unit): Unit =
    val requests = AtomicInteger(0)
    val conversions = AtomicInteger(0)
    val http = new Http:
      def get(url: Http.Url, headers: Vector[Http.Header]): Either[Plugin.Failure, Http.Answer] =
        val _ = requests.incrementAndGet()
        if url == Http.Url("https://example.test/thumb") && brokenThumbnail then Left(Plugin.Failure.NotFound)
        else
          Right(
            Http.Answer(
              Http.Answer.Status(200),
              Map(Http.Header.Name("content-type") -> mime),
              Http.Answer.Body.of(Text.bytes(bytes))
            )
          )
    val converter = new NewFigure.Thumbnails:
      def thumbnail(figure: NewFigure): Either[Problems, NewFigure] =
        val _ = conversions.incrementAndGet()
        assertEquals(figure.name, Name.importThumbnail(Asset.Key.lift.carried(record.key)))
        assertEquals(Bytes.vector(figure.bytes), bytes)
        if conversion == Conversion.Failed then Left(NonEmptyVector.one(PluginRenditions.Problem.NoImage(key)))
        else Right(PluginRenditionsSuite.this.thumbnail)
    val collection = new MediaCollection:
      def title: MediaCollection.Title = MediaCollection.Title("Fixture")
      def role: MediaItem.Role = MediaItem.Role("image")
      def search(place: MediaPlace, http: Http^): Either[Plugin.Failure, Vector[Either[Plugin.Failure, MediaItem]]] =
        Right(Vector.empty)
    val called = Guarded(Duration.ofSeconds(5), Clock.fixed(Instant.EPOCH, ZoneOffset.UTC), ProviderCalled.Journal.none)
      .media(Staged.Contribution(Plugin.Info.Id("fixture-media"), Registry.Id("fixture"), collection))
    val answer =
      PluginRenditions(called, Asset.Provider("fixture"), http, limit, fallback, converter, rule).download(record)
    check(answer, requests.get(), conversions.get())

  test("renditions retain bytes and normalized MIME and use converter fallback"):
    run() { (answer, requests, conversions) =>
      val found = answer.toOption.getOrElse(fail(answer.toString))
      assertEquals(found.figure.name, Name("fixture-picture-Vase_Rome"))
      assertEquals(found.figure.mime, Mime("image/png"))
      assertEquals(Bytes.vector(found.figure.bytes), bytes)
      assertEquals(found.thumbnail, Some(thumbnail))
      assertEquals((requests, conversions), (1, 1))
    }

  test("Own filenames use the safe statement key independently of provider and title"):
    run(record = item.modify(_.key).setTo(MediaItem.Key("File:Gate / à Rome.jpg")), rule = MediaMatchRule.Own) {
      (answer, requests, conversions) =>
        assertEquals(answer.map(_.figure.name), Right(Name("Gate_Rome.jpg")))
        assertEquals((requests, conversions), (1, 1))
    }

  test("Own originals and thumbnails retain provider dimensions while searched collections measure their bytes"):
    val record = item
      .modify(_.thumbUrl)
      .setTo(Some(MediaItem.ThumbUrl("https://example.test/thumb")))
      .modify(_.rendition)
      .setTo(
        Some(
          MediaRendition(
            MediaRendition.Mime("image/jpeg"),
            Some(MediaRendition.Width(1280)),
            Some(MediaRendition.Height(1037)),
            thumbWidth = Some(MediaRendition.ThumbWidth(330)),
            thumbHeight = Some(MediaRendition.ThumbHeight(267))
          )
        )
      )
    run(record = record, rule = MediaMatchRule.Own) { (answer, requests, conversions) =>
      val found = answer.toOption.get
      assertEquals(found.figure.width, Some(NewFigure.Width(1280)))
      assertEquals(found.figure.height, Some(NewFigure.Height(1037)))
      assertEquals(found.thumbnail.flatMap(_.width), Some(NewFigure.Width(330)))
      assertEquals(found.thumbnail.flatMap(_.height), Some(NewFigure.Height(267)))
      assertEquals((requests, conversions), (2, 0))
    }
    run(record = record) { (answer, requests, conversions) =>
      val found = answer.toOption.get
      assertEquals(found.figure.width, None)
      assertEquals(found.thumbnail.flatMap(_.width), None)
      assertEquals((requests, conversions), (2, 0))
    }

  test("advertised and actual oversized renditions are refused before conversion"):
    run(record =
      item
        .modify(_.rendition)
        .setTo(Some(MediaRendition(MediaRendition.Mime("image/jpeg"), bytes = Some(MediaRendition.Bytes(0L)))))
    ) { (answer, requests, conversions) =>
      assert(answer.isRight)
      assertEquals((requests, conversions), (1, 1))
    }
    run(record =
      item
        .modify(_.rendition)
        .setTo(Some(MediaRendition(MediaRendition.Mime("image/jpeg"), bytes = Some(MediaRendition.Bytes(4L)))))
    ) { (answer, requests, conversions) =>
      assertEquals(answer.left.map(_.head), Left(PluginRenditions.Problem.Oversized(key)))
      assertEquals((requests, conversions), (0, 0))
    }
    run(limit = PluginRenditions.Limit(2L)) { (answer, requests, conversions) =>
      assertEquals(answer.left.map(_.head), Left(PluginRenditions.Problem.Oversized(key)))
      assertEquals((requests, conversions), (1, 0))
    }

  test("non-image answers and records without an image are refused"):
    run(mime = Http.Header.Value.Text("text/html")) { (answer, requests, conversions) =>
      assertEquals(answer.left.map(_.head), Left(PluginRenditions.Problem.NotImage(key, Mime("text/html"))))
      assertEquals((requests, conversions), (1, 0))
    }
    run(record = item.modify(_.imageUrl).setTo(None)) { (answer, requests, conversions) =>
      assertEquals(answer.left.map(_.head), Left(PluginRenditions.Problem.NoImage(key)))
      assertEquals((requests, conversions), (0, 0))
    }

  test("provider thumbnails precede the converter and a failure uses the configured fallback"):
    val record = item.modify(_.thumbUrl).setTo(Some(MediaItem.ThumbUrl("https://example.test/thumb")))
    run(record = record) { (answer, requests, conversions) =>
      assertEquals(answer.map(_.thumbnail.map(_.bytes)), Right(Some(Bytes.from(bytes))))
      assertEquals((requests, conversions), (2, 0))
    }
    run(record = record, brokenThumbnail = true) { (answer, requests, conversions) =>
      assertEquals(answer.map(_.thumbnail), Right(Some(thumbnail)))
      assertEquals((requests, conversions), (2, 1))
    }
    run(record = record, brokenThumbnail = true, fallback = PluginRenditions.Fallback.None) {
      (answer, requests, conversions) =>
        assertEquals(answer.map(_.thumbnail), Right(None))
        assertEquals((requests, conversions), (2, 0))
    }
    run(record = record, brokenThumbnail = true, conversion = Conversion.Failed) { (answer, requests, conversions) =>
      assertEquals(answer.map(_.thumbnail), Right(None))
      assertEquals((requests, conversions), (2, 1))
    }
