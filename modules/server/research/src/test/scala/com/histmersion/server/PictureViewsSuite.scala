package com.histmersion
package server

import api.catalogue.places.Place as WirePlace
import config.media.CardConfig
import domain.catalogue.events.GeometryCodec
import domain.catalogue.gazetteer.GazetteerService
import domain.catalogue.places.{CatalogueState, PictureEquivalentsService, Place, PlacesControllers, PlaceService}
import domain.kernel.grant.Granted
import domain.kernel.paging.Paging
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.media.assets.{CardPicture, CardService, PictureTarget}
import server.views.PictureViews
import util.database.SharedMemory
import util.runtime.{Live, Scope}
import util.settings.Access

import hearth.kindlings.optics.syntax.*
import munit.FunSuite
import sttp.client4.{basicRequest, DefaultSyncBackend}
import sttp.model.Uri
import sttp.tapir.server.netty.sync.NettySyncServer

import java.util.concurrent.atomic.AtomicInteger

final class PictureViewsSuite extends FunSuite:
  test("place pictures are read only for the counted hover card"):
    val transactions = SharedMemory()
    val id = Place.Id("card")
    val state = transactions.cell(CatalogueState(places = Map(id -> Place(id, Place.Label("Card")))))
    val places = PlaceService.InMemory(
      state,
      GeometryCodec(),
      GazetteerService.ToleranceKm(10.0),
      candidates = Place.Search.Candidates(200)
    )
    given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
    val found = places.get(id, None).getOrElse(fail("no place"))
    val detail = PlacesControllers.wireDetail(found, None)
    val reads = AtomicInteger(0)
    val cards = new CardService:
      def cards(
          target: PictureTarget,
          distance: PictureEquivalentsService.Kilometres,
          limit: Paging.Size
      ): Either[Problems, Vector[CardPicture]] =
        val _ = (target, distance, limit)
        val _ = reads.incrementAndGet()
        Right(Vector.empty)
    val view = PictureViews(
      cards,
      Live.fixed(CardConfig(PictureEquivalentsService.Kilometres(3.0), Paging.Size(4))),
      transactions
    ).places
    assertEquals(view.read(Right(detail)), Right(detail))
    assertEquals(reads.get(), 0)
    val counted = detail
      .modify(_.counts)
      .setTo(
        Some(
          WirePlace.Counts(
            sources = WirePlace.Count(0),
            findings = WirePlace.Count(0),
            articles = WirePlace.Count(0),
            events = WirePlace.Count(0)
          )
        )
      )
    assertEquals(view.read(Right(counted)), Right(counted))
    assertEquals(reads.get(), 1)

  test("event put and patch responses use the card presentation in their write transaction"):
    val loopback = Access.Written("127.0.0.0/8").network.getOrElse(fail("no network"))
    val fixture =
      TestResearchComposition.Boot(TestResearchDefaults.bundled, Vector(loopback), TestResearchDefaults.owner)
    val base = fixture.composition
    val reads = AtomicInteger(0)
    val cards = new CardService:
      def cards(
          target: PictureTarget,
          distance: PictureEquivalentsService.Kilometres,
          limit: Paging.Size
      ): Either[Problems, Vector[CardPicture]] =
        val _ = (target, distance, limit)
        val _ = reads.incrementAndGet()
        Right(Vector.empty)
    val composition =
      fixture.over(fixture.part.serving(base.sources, base.findings, base.citations, storedCards = Some(cards)))
    val server = NettySyncServer(composition.options).host("127.0.0.1").port(0).addEndpoints(composition.served.toList)
    Scope.supervisedWith(composition) {
      val binding = summon[Scope].lendingWith(composition)(server.start())
      val client = DefaultSyncBackend()
      try
        val uri = Uri.unsafeParse(s"http://127.0.0.1:${binding.port}/api/events/card-event")
        val put = basicRequest.put(uri).contentType("application/json").body("""{"label":"Card event"}""").send(client)
        assertEquals(put.code.code, 200, put.body.merge)
        assertEquals(reads.get(), 1)
        val patch =
          basicRequest.patch(uri).contentType("application/json").body("""{"label":"Changed event"}""").send(client)
        assertEquals(patch.code.code, 200, patch.body.merge)
        assertEquals(reads.get(), 2)
      finally client.close()
    }
