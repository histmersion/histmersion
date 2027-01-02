package com.histmersion
package server

import domain.catalogue.events.Event
import domain.catalogue.evidence.Attestation
import domain.catalogue.places.CatalogueState
import domain.kernel.time.Year
import util.runtime.Scope
import util.settings.{Access, Roles}

import munit.FunSuite
import sttp.client4.{basicRequest, DefaultSyncBackend}
import sttp.model.Uri
import sttp.tapir.server.netty.sync.NettySyncServer

final class EvidenceHttpSuite extends FunSuite:
  private val reference =
    """histmersion {
      |  server {
      |    port = 8000
      |    port = ${?HISTMERSION_PORT}
      |  }
      |}
      |""".stripMargin

  private def loopback: Access.Network = Access.Written("127.0.0.0/8").network.getOrElse(fail("no network"))

  private def event(id: Event.Id, label: Event.Label): Event = Event(
    id = id,
    label = label,
    kind = Event.Kind("battle"),
    timeSpan = Event.TimeSpan(notBefore = Some(Year(-1310L)), notAfter = Some(Year(-1290L))),
    historicity = Event.Historicity.Attested,
    placeId = None,
    parentId = None,
    description = None,
    citekey = None,
    scale = Event.Scale.Local,
    scaleStated = Event.ScaleStated.Inferred,
    tier = Event.Tier.Attested,
    precision = Event.Precision.Precise,
    central = None,
    plusMinus = None,
    datingMethod = None,
    names = Vector.empty,
    catalogue = None,
    wikidata = None,
    geometry = None,
    creator = None,
    createdAt = None
  )

  private val zzBattle: Event = event(Event.Id("zz_battle"), Event.Label("Battle of Zzhill"))
  private val zzWar: Event = event(Event.Id("zz_war"), Event.Label("The Zzmarch war"))

  private def state: CatalogueState = CatalogueState(
    events = Map(zzBattle.id -> zzBattle, zzWar.id -> zzWar),
    linkChecks = Set(Event.Id("zz_war")),
    candidates = Map(
      Event.Id("zz_war") -> Vector(
        Event.Candidate(
          eventId = Event.Id("zz_war"),
          citekey = Event.Citekey("zzhill1990_battle"),
          score = Event.Candidate.Score(0.9),
          status = Event.Candidate.Status.Confirmed,
          findings = Vector.empty,
          passages = Vector.empty,
          reasons = Vector.empty,
          title = None
        )
      )
    ),
    canonicalSources = Map("zzhill1990_battle" -> Event.Citekey("zzhill1990_battle")),
    attestations = Vector(
      Attestation(
        id = Attestation.Id(1L),
        citekey = Event.Citekey("zzhill1990_battle"),
        targetType = Attestation.TargetType.Event,
        targetId = Attestation.TargetId("zz_war"),
        quote = Some(Attestation.Quote("fought below the walls"))
      )
    )
  )

  private def get(trustedAs: Roles.Name)(paths: String*): Vector[(Int, String)] =
    val composition = TestResearchComposition.Boot(reference, Vector(loopback), trustedAs)
    composition.catalogue.set(state)
    Scope.supervised {
      val binding = summon[Scope]
        .lending(
          NettySyncServer().host("127.0.0.1").port(0).addEndpoints(composition.composition.endpoints.toList).start()
        )
      val backend = DefaultSyncBackend()
      try
        paths.map { path =>
          val answer = basicRequest
            .get(Uri.parse(s"http://127.0.0.1:${binding.port}/api/$path").getOrElse(fail("uri")))
            .send(backend)
          (answer.code.code, answer.body.fold(identity, identity))
        }.toVector
      finally backend.close()
    }

  test("a reader reads the leads and the stored links, is refused only the compute, and a missing event is 404"):
    val found = get(TestResearchDefaults.reader)(
      "events",
      "attestations",
      "events/links",
      "events/zz_war/links",
      "events/zz_battle/links",
      "events/zz_none/links"
    )
    assertEquals(
      found.map(_._1),
      Vector(200, 200, 200, 200, 403, 404),
      found.map(f => s"${f._1} ${f._2.take(200)}").mkString(" | ")
    )
    assert(found(0)._2.contains("zz_battle"), found(0)._2)
    assert(found(1)._2.contains("zzhill1990_battle"), found(1)._2)
    assert(found(2)._2.contains("\"leads\":"), found(2)._2)
    assert(found(3)._2.contains("zzhill1990_battle"), found(3)._2)
    assert(
      found(4)._2.contains(""""group":"grant"""") && found(4)._2.contains(""""case":"NotPermitted""""),
      found(4)._2
    )
    assert(found(5)._2.contains(""""group":"event"""") && found(5)._2.contains(""""case":"Missing""""), found(5)._2)

  test("the owner computes the unchecked event's links over HTTP"):
    val found = get(TestResearchDefaults.owner)("events/zz_battle/links")
    assertEquals(found.map(_._1), Vector(200))

  test("an unknown attestation target type is refused 400 over HTTP"):
    val found = get(TestResearchDefaults.reader)("attestations?targetType=planet")
    assertEquals(found.map(_._1), Vector(400))
    assert(found.head._2.contains(""""group":"attestation""""), found.head._2)
    assert(found.head._2.contains(""""case":"UnknownTarget""""), found.head._2)
