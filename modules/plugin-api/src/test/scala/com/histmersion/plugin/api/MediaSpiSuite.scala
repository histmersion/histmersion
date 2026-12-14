package com.histmersion
package plugin.api

import munit.FunSuite

final class MediaSpiSuite extends FunSuite:
  private def http: Http = new Http:
    def get(url: Http.Url, headers: Vector[Http.Header]): Either[Plugin.Failure, Http.Answer] = Left(
      Plugin.Failure.Unreachable
    )
  private def item(key: String): MediaItem = MediaItem(
    MediaItem.Key.of(key),
    MediaItem.Title("Crafted"),
    MediaItem.PageUrl("https://example.test/record"),
    None,
    Left(Plugin.Failure.NotFound)
  )
  private val collection = new MediaCollection:
    def title: MediaCollection.Title = MediaCollection.Title("Crafted")
    def role: MediaItem.Role = MediaItem.Role("image")
    def search(place: MediaPlace, http: Http^): Either[Plugin.Failure, Vector[Either[Plugin.Failure, MediaItem]]] =
      val _ = http
      if place.id.plain == "missing" then Left(Plugin.Failure.Unreachable)
      else Right(Vector(Left(Plugin.Failure.NotFound), Right(item(place.id.plain)), Right(item("second"))))
    override def complete(value: MediaItem, http: Http^): Either[Plugin.Failure, MediaItem] =
      val _ = http
      if value.key.plain == "missing" then Left(Plugin.Failure.NotFound) else Right(value)

  test("default batch search retains target order, relevance rank, unreadable items and unanswered targets"):
    val places = Vector("one", "missing").map(id => MediaPlace(MediaPlace.Id.of(id), MediaPlace.Label("Crafted")))
    val event = MediaEvent(MediaEvent.Id("event"), MediaEvent.Label("Crafted"))
    val found = collection.searchTargets(places, Vector(event), http)
    assertEquals(found.asked.map(_.id.plain), Vector("one", "missing", "event"))
    assertEquals(found.unanswered.map(_.id.plain), Set("missing"))
    assertEquals(found.read.plain, 3)
    assertEquals(found.failed.size, 2)
    assertEquals(found.uses.map(_.rank.plain), Vector(0, 1))
    assertEquals(found.uses.map(_.item.key.plain), Vector("one", "second"))

  test("default batch completion retains successful keys and individual failures"):
    val result = collection.completeAll(Vector(item("one"), item("missing")), http)
    assertEquals(result.items.keySet.map(_.plain), Set("one"))
    assertEquals(result.failed.map(_.about.plain), Vector("missing"))

  test("default collection metadata preserves master's searched collection contract"):
    assertEquals(collection.matchRule, MediaMatchRule.Museum)
    assertEquals(collection.asks, Set(MediaTarget.Places))
    assertEquals(collection.roles, Set(MediaItem.Role("image")))
    assertEquals(collection.perPlace.plain, 3)
    assertEquals(collection.requestIntervalMs.plain, 1000)
    assertEquals(collection.check, Right(()))
