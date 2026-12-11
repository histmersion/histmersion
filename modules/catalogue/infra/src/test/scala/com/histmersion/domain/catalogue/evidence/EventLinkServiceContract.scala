package com.histmersion
package domain.catalogue.evidence

import domain.catalogue.events.Event
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal

import munit.FunSuite

abstract class EventLinkServiceContract extends FunSuite:
  protected def withSeeded[A](use: EventLinkService => A): A

  protected val web: Creator = Creator.Manual(Creator.Part.Known(Creator.Surface.Rest))

  protected def candidate(
      eventId: Event.Id,
      citekey: Event.Citekey,
      score: Double,
      status: Event.Candidate.Status
  ): Event.Candidate =
    Event.Candidate(
      eventId = eventId,
      citekey = citekey,
      score = Event.Candidate.Score.lifted(score),
      status = status,
      findings = Vector.empty,
      passages = Vector.empty,
      reasons = Vector.empty,
      title = None
    )

  test("links computes candidates from near findings on first call and marks the event checked"):
    withSeeded { links =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = web
      assertEquals(links.checked(EvidenceSamples.zzBattle.id).getOrElse(false), false)
      val page = links.links(EvidenceSamples.zzBattle.id).getOrElse(fail("links"))
      assertEquals(page.eventId, EvidenceSamples.zzBattle.id)
      assertEquals(page.label, EvidenceSamples.zzBattle.label)
      assertEquals(page.candidates.map(_.citekey), Vector(Event.Citekey.lifted("zzvolc2004_ash")))
      val found = page.candidates.head
      assertEquals(Event.Candidate.Score.rawOf(found.score), 0.6)
      assertEquals(found.status, Event.Candidate.Status.Proposed)
      assertEquals(found.findings.map(Event.Candidate.Finding.rawOf), Vector("zzf_near"))
      assert(
        found.reasons
          .map(Event.Candidate.Reason.rawOf)
          .contains("1 finding within 0 km (nearest 0 km), 1 overlapping in time")
      )
      assertEquals(links.checked(EvidenceSamples.zzBattle.id).getOrElse(false), true)
      val again = links.links(EvidenceSamples.zzBattle.id).getOrElse(fail("links again"))
      assertEquals(again.candidates.map(_.citekey), Vector(Event.Citekey.lifted("zzvolc2004_ash")))
    }

  test("links returns stored candidates without recomputing when checked and non-empty"):
    withSeeded { links =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = web
      val ck = Event.Citekey.lifted("zzhill1990_battle")
      val _ = links
        .save(
          EvidenceSamples.zzBattle.id,
          Vector(candidate(EvidenceSamples.zzBattle.id, ck, 0.9, Event.Candidate.Status.Proposed))
        )
        .getOrElse(fail("save"))
      assertEquals(
        links.setStatus(EvidenceSamples.zzBattle.id, ck, Event.Candidate.Status.Confirmed).getOrElse(false),
        true
      )
      val page = links.links(EvidenceSamples.zzBattle.id).getOrElse(fail("links"))
      assertEquals(page.candidates.map(_.citekey), Vector(ck))
      assertEquals(page.candidates.map(_.status), Vector(Event.Candidate.Status.Confirmed))
    }

  test("links recomputes when checked but nothing is stored, and a rejected row stays rejected and hidden"):
    withSeeded { links =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = web
      val ck = Event.Citekey.lifted("zzvolc2004_ash")
      val _ = links.save(EvidenceSamples.zzBattle.id, Vector.empty).getOrElse(fail("save empty"))
      assertEquals(links.checked(EvidenceSamples.zzBattle.id).getOrElse(false), true)
      assertEquals(
        links.candidates(EvidenceSamples.zzBattle.id, EventLinkService.Rejected.Hidden).getOrElse(fail("candidates")),
        Vector.empty
      )
      val computed = links.links(EvidenceSamples.zzBattle.id).getOrElse(fail("links"))
      assertEquals(computed.candidates.map(_.citekey), Vector(ck))

      assertEquals(
        links.setStatus(EvidenceSamples.zzBattle.id, ck, Event.Candidate.Status.Rejected).getOrElse(false),
        true
      )
      assertEquals(
        links.candidates(EvidenceSamples.zzBattle.id, EventLinkService.Rejected.Hidden).getOrElse(fail("candidates")),
        Vector.empty
      )
      assertEquals(
        links
          .candidates(EvidenceSamples.zzBattle.id, EventLinkService.Rejected.Listed)
          .getOrElse(fail("listed"))
          .map(_.status),
        Vector(Event.Candidate.Status.Rejected)
      )
      val afterReject = links.links(EvidenceSamples.zzBattle.id).getOrElse(fail("links after reject"))
      assertEquals(afterReject.candidates, Vector.empty)
      assertEquals(
        links
          .candidates(EvidenceSamples.zzBattle.id, EventLinkService.Rejected.Listed)
          .getOrElse(fail("listed"))
          .map(_.status),
        Vector(Event.Candidate.Status.Rejected)
      )
    }

  test("setStatus refuses an unknown citekey and a later save keeps a confirmed status"):
    withSeeded { links =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = web
      val ck = Event.Citekey.lifted("zzhill1990_battle")
      val _ = links
        .save(
          EvidenceSamples.zzWar.id,
          Vector(candidate(EvidenceSamples.zzWar.id, ck, 0.9, Event.Candidate.Status.Proposed))
        )
        .getOrElse(fail("save"))
      assertEquals(
        links.setStatus(EvidenceSamples.zzWar.id, ck, Event.Candidate.Status.Confirmed).getOrElse(false),
        true
      )
      assertEquals(
        links
          .setStatus(EvidenceSamples.zzWar.id, Event.Citekey.lifted("zznone2000"), Event.Candidate.Status.Rejected)
          .getOrElse(true),
        false
      )
      val _ = links
        .save(
          EvidenceSamples.zzWar.id,
          Vector(candidate(EvidenceSamples.zzWar.id, ck, 0.5, Event.Candidate.Status.Proposed))
        )
        .getOrElse(fail("save again"))
      val stored = links.candidates(EvidenceSamples.zzWar.id, EventLinkService.Rejected.Hidden) match
        case Right(rows) => rows
        case Left(_)     => fail("stored")
      assertEquals(
        stored.map(c => (c.citekey, c.status, Event.Candidate.Score.rawOf(c.score))),
        Vector((ck, Event.Candidate.Status.Confirmed, 0.5))
      )
    }
