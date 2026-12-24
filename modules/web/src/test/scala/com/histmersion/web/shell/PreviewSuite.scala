package com.histmersion
package web.shell

import api.catalogue.events.Event
import api.catalogue.places.Place
import api.kernel.ApiKey
import api.kernel.operation.Permission
import api.kernel.time.Year
import api.library.Citekey
import api.research.articles.Slug
import web.activity.ActivitySuite
import web.kernel.entitlement.Entitlements
import web.kernel.request.{Call, Fetcher}

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import com.raquo.laminar.api.L.*
import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}
import org.scalajs.dom.{document, KeyboardEvent, KeyboardEventInit, MouseEvent, MouseEventInit}

import scala.annotation.tailrec

final class PreviewSuite extends FunSuite:
  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(300), property)
    assert(result.passed, result.status.toString)

  private def card(title: String): Preview.Card = Preview.Card(title, Vector.empty, None)

  @tailrec private def filled(cache: Preview.Cache, rest: List[Preview.Item]): Preview.Cache = rest match
    case item :: tail => filled(cache.put(item, card(item.toString)), tail)
    case Nil          => cache

  test("a link to a source, article, place or event is previewed; any other link is not"):
    assertEquals(Preview.Item.of("/source/zz_walls"), Some(Preview.Item.Source(Citekey("zz_walls"))))
    assertEquals(Preview.Item.of("/article/the%20walls?x=1#top"), Some(Preview.Item.Article(Slug("the walls"))))
    assertEquals(Preview.Item.of("/place/pleiades%3A1"), Some(Preview.Item.Place(Place.Id("pleiades:1"))))
    assertEquals(Preview.Item.of("/event/vesuvius-79"), Some(Preview.Item.Event(Event.Id("vesuvius-79"))))
    assertEquals(Preview.Item.of("/settings/about"), None)
    assertEquals(Preview.Item.of("/place/"), None)
    assertEquals(Preview.Item.of("/place/%E0%A4%A"), None)
    assertEquals(Preview.Item.of("https://example.org/source/zz"), None)

  test("the cache never holds more than its capacity, keeps the newest and answers what it holds"):
    val items = Gen.choose(0, 20).flatMap(n => Gen.const(Preview.Item.of(s"/event/event-$n").get))
    holds(Prop.forAll(Gen.choose(1, 6), Gen.listOf(items)) { (capacity, put) =>
      val kept = filled(Preview.Cache.empty(capacity), put)
      kept.held.size <= capacity && kept.order.size == kept.held.size &&
      put.lastOption.forall(last => kept.get(last).contains(card(last.toString))) &&
      put.reverse.distinct.take(capacity).forall(kept.holds)
    })

  test("a card's lines leave out what is unknown"):
    assertEquals(Preview.Card.joined("eruption", "", "79 CE"), Vector("eruption · 79 CE"))
    assertEquals(Preview.Card.joined("", ""), Vector.empty)

  test("hovering an event link shows its card after the pause, from the cache the second time; Escape hides it"):
    val event = Event.Summary(
      id = Event.Id("event one"),
      label = Event.Label("The eruption"),
      kind = Event.Kind("eruption"),
      timeSpan =
        Event.TimeSpan(notBefore = Some(Year(79L)), beginBy = None, endFrom = None, notAfter = Some(Year(79L))),
      historicity = Event.Historicity("historical"),
      placeId = None,
      parentId = None,
      description = Some(Event.Description("A recorded eruption")),
      citekey = None,
      scale = Event.Scale("local"),
      scaleStated = Event.ScaleStated(literal = true),
      tier = Event.Tier("attested"),
      precision = Event.Precision("exact"),
      central = None,
      plusMinus = None,
      datingMethod = None
    )
    val entry = Event.Entry(
      event = event,
      geometry = None,
      parent = None,
      children = Vector.empty,
      datings = Vector.empty,
      edges = Vector.empty,
      participants = Vector.empty,
      wikidata = None,
      media = Vector.empty,
      tier = Event.Tier("attested"),
      names = Vector.empty,
      catalogue = Vector.empty,
      sources = Vector.empty,
      findings = Vector.empty,
      articles = Vector.empty,
      candidates = Vector.empty,
      leads = Vector.empty,
      corrections = Vector.empty,
      creator = None,
      createdAt = None
    )
    val calls = Var(Vector.empty[Call])
    val transport = new Fetcher:
      def open(key: ApiKey): EventStream[Fetcher.Answer] = EventStream.empty
      def send(call: Call): EventStream[Fetcher.Answer] =
        calls.update(_ :+ call)
        EventStream.fromValue(Fetcher.Answer.Answered(200, writeToString(entry)))
    val reader = Entitlements.of(Vector(Permission.Name("catalogue.read")))
    val container = document.createElement("div")
    val _ = document.body.appendChild(container)
    val link = document.createElement("a")
    link.setAttribute("href", "/event/event%20one")
    link.textContent = "the eruption"
    val _ = container.appendChild(link)
    val host = document.createElement("div")
    val _ = container.appendChild(host)
    val root = render(host, Preview(transport, ActivitySuite.config, Preview.Pause.Immediate).element(reader))
    def hover(): Unit =
      val init = new MouseEventInit {}
      init.bubbles = true
      val _ = link.dispatchEvent(new MouseEvent("mouseover", init))
    def preview = host.querySelector(".preview-card")
    try
      hover()
      assertEquals(calls.now().map(_.path), Vector("/api/events/event%20one"))
      assert(!preview.classList.contains("is-hidden"))
      assert(preview.textContent.contains("The eruption"), preview.textContent)
      assert(preview.textContent.contains("A recorded eruption"), preview.textContent)
      val init = new KeyboardEventInit {}
      init.key = "Escape"
      init.bubbles = true
      val _ = document.dispatchEvent(new KeyboardEvent("keydown", init))
      assert(preview.classList.contains("is-hidden"))
      hover()
      assertEquals(calls.now().size, 1, "the second hover is answered from the cache")
      assert(!preview.classList.contains("is-hidden"))
    finally
      val _ = root.unmount()
      container.remove()
