package com.histmersion
package config.settings

import util.settings.Setting

import munit.FunSuite

final class UiSuite extends FunSuite:
  private val reference = String(getClass.getClassLoader.getResourceAsStream("reference.conf").readAllBytes(), "UTF-8")

  private def ui(user: Option[String]): Either[Setting.Problem, Ui] =
    Layers
      .of(reference, Layers.UserFile(path = None, text = user), Map.empty)
      .flatMap(layers => Ui.of(layers.resolved))

  test("the bundled defaults are the web page's master shipped"):
    val found = ui(None).fold(problem => fail(problem.toString), identity)
    assertEquals(found.tiles, Ui.Tiles("https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png"))
    assertEquals(found.tilesMaxZoom, Ui.Zoom(12))
    assertEquals(found.pageSize, Ui.Rows(20))
    assertEquals(found.maxBuckets, Ui.Limit(2000))
    assertEquals(found.doiResolver, Ui.DoiResolver("https://doi.org/"))
    assertEquals(found.baseMapSource, Ui.BaseMapSource("auto"))
    assertEquals(
      found.debounce,
      Ui.Debounce(
        suggestMs = Ui.Millis(150),
        searchMs = Ui.Millis(400),
        reloadMs = Ui.Millis(250),
        previewMs = Ui.Millis(60)
      )
    )
    assertEquals(
      found.time,
      Ui.Time(min = Ui.Year(-12000L), max = Ui.Year(2026L), defaultFrom = Ui.Year(-3500L), defaultTo = Ui.Year(-500L))
    )
    assertEquals(found.published, Ui.Published(min = Ui.Year(1850L), max = Ui.Year(2026L)))
    assertEquals(found.events.localFadeSeconds, Ui.Interval(2.5))
    assertEquals(found.mapTiles, Ui.MapTiles(maxZoom = Ui.Zoom(11), playbackBucketSeconds = Ui.Interval(1.0)))
    assertEquals(
      found.mapStart,
      Ui.MapStart(
        mode = Ui.MapStart.Mode("last"),
        lat = Ui.Degrees(37.0),
        lon = Ui.Degrees(30.0),
        zoom = Ui.MapStart.Level(5.0),
        label = Ui.MapStart.Label("Anatolia")
      )
    )

  test("a user's value replaces the default"):
    assertEquals(ui(Some("histmersion.ui.page-size = 50")).map(_.pageSize), Right(Ui.Rows(50)))
    assertEquals(
      ui(Some("histmersion.ui.doi-resolver = \"https://example.test/doi/\"")).map(_.doiResolver),
      Right(Ui.DoiResolver("https://example.test/doi/"))
    )

  test("a value of the wrong kind is refused, naming the block"):
    assertEquals(
      ui(Some("histmersion.ui.page-size = many")).map(_.pageSize),
      Left(Setting.Problem.Malformed(Setting.Key("histmersion.ui")))
    )
