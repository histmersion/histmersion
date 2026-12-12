package com.histmersion
package domain.catalogue.evidence

import domain.catalogue.events.Event
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal

import java.util.concurrent.atomic.AtomicReference
import munit.FunSuite

abstract class EventLinkServiceContract extends FunSuite:
  protected def withSeeded[A](use: EventLinkService => A): A
  protected def withAttesting[A](use: EventLinkService => A): A
  protected def withLiveSettings[A](
      use: (EventLinkService, AtomicReference[EventLinkService.Settings]) => A
  ): A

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

  test(
    "links lists the stored candidates of a checked event, even when none is stored, and a rejected row stays rejected and hidden"
  ):
    withSeeded { links =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = web
      val ck = Event.Citekey.lifted("zzvolc2004_ash")
      val _ = links.save(EvidenceSamples.zzWar.id, Vector.empty).getOrElse(fail("save empty"))
      assertEquals(links.checked(EvidenceSamples.zzWar.id).getOrElse(false), true)
      assertEquals(
        links.candidates(EvidenceSamples.zzWar.id, EventLinkService.Rejected.Hidden).getOrElse(fail("candidates")),
        Vector.empty
      )
      val listed = links.links(EvidenceSamples.zzWar.id).getOrElse(fail("links"))
      assertEquals(listed.candidates, Vector.empty, "a checked event is listed as stored, never recomputed")
      assertEquals(
        links
          .candidates(EvidenceSamples.zzWar.id, EventLinkService.Rejected.Listed)
          .getOrElse(fail("listed")),
        Vector.empty,
        "the list did not recompute behind the caller's back"
      )

      val computed = links.links(EvidenceSamples.zzBattle.id).getOrElse(fail("links battle"))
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

  test("links refuses a missing event with Missing and follows a rename to the current event"):
    withSeeded { links =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = web
      val missing = Event.Id.lifted("zz_none")
      links.links(missing) match
        case Left(problems) =>
          assertEquals(problems.length, 1)
          assertEquals(problems.head, Event.Problem.Missing(missing))
        case Right(_) => fail("expected Missing")
      links.recompute(missing) match
        case Left(problems) => assertEquals(problems.head, Event.Problem.Missing(missing))
        case Right(_)       => fail("expected Missing")
      links.apply(
        missing,
        EventLinkService.Apply(EventLinkService.Recompute.lifted(false), Vector.empty, Vector.empty)
      ) match
        case Left(problems) => assertEquals(problems.head, Event.Problem.Missing(missing))
        case Right(_)       => fail("expected Missing")

      val alias = Event.Id.lifted("zz_ash")
      val renamed = links.links(alias).getOrElse(fail("links of a renamed event"))
      assertEquals(renamed.eventId, EvidenceSamples.gvp.id)
      assertEquals(renamed.label, EvidenceSamples.gvp.label)
      assertEquals(links.checked(alias).getOrElse(false), true, "the check was recorded under the current id")
      assertEquals(links.candidates(alias, EventLinkService.Rejected.Listed).getOrElse(fail("candidates")).size, 0)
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

  protected def passageOf: Event.Candidate.Passage = Event.Candidate.Passage(
    name = Event.Candidate.Passage.Name("Eruption"),
    quote = Event.Candidate.Passage.Quote("eruption"),
    start = Event.Candidate.Passage.Start(7L),
    end = Event.Candidate.Passage.End(15L),
    context = Event.Candidate.Passage.Context("Sample eruption nearby.")
  )

  test("apply confirms a passage-bearing candidate into an attestation, refuses an already attested one and rejects"):
    withAttesting { links =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = web
      val ck = Event.Citekey.lifted("zzhill1990_battle")
      val other = Event.Citekey.lifted("zzvolc2004_ash")
      val _ = links
        .save(
          EvidenceSamples.zzWar.id,
          Vector(
            candidate(EvidenceSamples.zzWar.id, ck, 0.9, Event.Candidate.Status.Proposed)
              .copy(passages = Vector(passageOf)),
            candidate(EvidenceSamples.zzWar.id, other, 0.5, Event.Candidate.Status.Proposed)
          )
        )
        .getOrElse(fail("save"))
      val applied = links
        .apply(
          EvidenceSamples.zzWar.id,
          EventLinkService.Apply(
            recompute = EventLinkService.Recompute.lifted(false),
            confirm = Vector(ck),
            reject = Vector(other)
          )
        )
        .getOrElse(fail("apply"))
      assertEquals(
        applied.attested.map(a =>
          (
            Event.Citekey.rawOf(a.citekey),
            Attestation.TargetId.rawOf(a.targetId),
            a.quote.map(Attestation.Quote.rawOf)
          )
        ),
        Vector(("zzhill1990_battle", "zz_war", Some("eruption")))
      )
      assertEquals(applied.refused, Vector.empty[EventLinkService.Result.Refused])
      assertEquals(applied.rejected.map(Event.Citekey.rawOf), Vector("zzvolc2004_ash"))
      assertEquals(
        applied.links.candidates.map(c => (Event.Citekey.rawOf(c.citekey), c.status)),
        Vector(("zzhill1990_battle", Event.Candidate.Status.Confirmed))
      )
      val again = links
        .apply(
          EvidenceSamples.zzWar.id,
          EventLinkService.Apply(
            recompute = EventLinkService.Recompute.lifted(false),
            confirm = Vector(ck),
            reject = Vector.empty
          )
        )
        .getOrElse(fail("apply again"))
      assertEquals(again.attested, Vector.empty[Attestation])
      assertEquals(
        again.refused.map(EventLinkService.Result.Refused.rawOf),
        Vector("zzhill1990_battle: already attests it")
      )
      val noPassage = links
        .apply(
          EvidenceSamples.zzWar.id,
          EventLinkService.Apply(
            recompute = EventLinkService.Recompute.lifted(false),
            confirm = Vector(other),
            reject = Vector.empty
          )
        )
        .getOrElse(fail("apply no passage"))
      assertEquals(
        noPassage.refused.map(EventLinkService.Result.Refused.rawOf),
        Vector("zzvolc2004_ash: no passage names it")
      )
      val seeded = links
        .apply(
          EvidenceSamples.zzBattle.id,
          EventLinkService.Apply(
            recompute = EventLinkService.Recompute.lifted(false),
            confirm = Vector(other),
            reject = Vector.empty
          )
        )
        .getOrElse(fail("apply seeded"))
      assertEquals(
        seeded.refused.map(EventLinkService.Result.Refused.rawOf),
        Vector("zzvolc2004_ash: already attests it")
      )
      val own = links
        .apply(
          EvidenceSamples.zzBattle.id,
          EventLinkService.Apply(
            recompute = EventLinkService.Recompute.lifted(false),
            confirm = Vector(ck),
            reject = Vector.empty
          )
        )
        .getOrElse(fail("apply own"))
      assertEquals(
        own.refused.map(EventLinkService.Result.Refused.rawOf),
        Vector("zzhill1990_battle: already attests it")
      )
    }

  test("apply with recompute recomputes the candidates first"):
    withAttesting { links =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = web
      val applied = links
        .apply(
          EvidenceSamples.zzBattle.id,
          EventLinkService.Apply(
            recompute = EventLinkService.Recompute.lifted(true),
            confirm = Vector.empty,
            reject = Vector.empty
          )
        )
        .getOrElse(fail("apply"))
      assertEquals(
        applied.links.candidates.map(c => Event.Citekey.rawOf(c.citekey)),
        Vector("zzvolc2004_ash")
      )
      assertEquals(applied.attested, Vector.empty[Attestation])
      assertEquals(applied.refused, Vector.empty[EventLinkService.Result.Refused])
    }

  test(
    "storedLinks answers read-only: the stored list of a checked event, None when a compute is needed, Missing otherwise"
  ):
    withSeeded { links =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = web
      val ck = Event.Citekey.lifted("zzhill1990_battle")
      assertEquals(links.storedLinks(EvidenceSamples.zzWar.id).getOrElse(fail("stored war")), None)
      assertEquals(links.storedLinks(Event.Id.lifted("zz_ash")).getOrElse(fail("stored alias")), None)
      links.storedLinks(Event.Id.lifted("zz_none")) match
        case Left(problems) => assertEquals(problems.head, Event.Problem.Missing(Event.Id.lifted("zz_none")))
        case Right(_)       => fail("expected Missing")
      val _ = links
        .save(
          EvidenceSamples.zzWar.id,
          Vector(candidate(EvidenceSamples.zzWar.id, ck, 0.9, Event.Candidate.Status.Proposed))
        )
        .getOrElse(fail("save"))
      val stored = links.storedLinks(EvidenceSamples.zzWar.id).getOrElse(fail("stored after save"))
      assertEquals(stored.map(_.candidates.map(_.citekey)), Some(Vector(ck)))
      assertEquals(stored.map(_.eventId), Some(EvidenceSamples.zzWar.id))
    }

  test("stored candidates come back in one total order: confirmed first, then score, then citekey"):
    withSeeded { links =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = web
      val id = EvidenceSamples.zzWar.id
      val hill = Event.Citekey.lifted("zzhill1990_battle")
      val volc = Event.Citekey.lifted("zzvolc2004_ash")
      val _ = links
        .save(
          id,
          Vector(
            candidate(id, hill, 0.5, Event.Candidate.Status.Proposed),
            candidate(id, volc, 0.5, Event.Candidate.Status.Proposed)
          )
        )
        .getOrElse(fail("save"))
      assertEquals(
        links
          .candidates(id, EventLinkService.Rejected.Listed)
          .getOrElse(fail("listed"))
          .map(c => (Event.Citekey.rawOf(c.citekey), c.status)),
        Vector(
          ("zzhill1990_battle", Event.Candidate.Status.Proposed),
          ("zzvolc2004_ash", Event.Candidate.Status.Proposed)
        ),
        "equal scores tie-break on the citekey"
      )
      assertEquals(
        links.setStatus(id, volc, Event.Candidate.Status.Confirmed).getOrElse(false),
        true
      )
      assertEquals(
        links
          .candidates(id, EventLinkService.Rejected.Listed)
          .getOrElse(fail("listed confirmed"))
          .map(c => (Event.Citekey.rawOf(c.citekey), c.status)),
        Vector(
          ("zzvolc2004_ash", Event.Candidate.Status.Confirmed),
          ("zzhill1990_battle", Event.Candidate.Status.Proposed)
        ),
        "a confirmed candidate leads despite the equal score"
      )
      assertEquals(
        links.setStatus(id, hill, Event.Candidate.Status.Rejected).getOrElse(false),
        true
      )
      val _ =
        links.save(id, Vector(candidate(id, hill, 0.9, Event.Candidate.Status.Proposed))).getOrElse(fail("resave"))
      assertEquals(
        links
          .candidates(id, EventLinkService.Rejected.Listed)
          .getOrElse(fail("listed resave"))
          .map(c => (Event.Citekey.rawOf(c.citekey), c.status, Event.Candidate.Score.rawOf(c.score))),
        Vector(
          ("zzvolc2004_ash", Event.Candidate.Status.Confirmed, 0.5),
          ("zzhill1990_battle", Event.Candidate.Status.Rejected, 0.9)
        ),
        "confirmed still leads over a higher-scored rejected row, which keeps its status on resave"
      )
      assertEquals(
        links.links(id).getOrElse(fail("links")).candidates.map(c => Event.Citekey.rawOf(c.citekey)),
        Vector("zzvolc2004_ash")
      )
    }

  test("links reads the link settings live on every compute"):
    withLiveSettings { (links, settings) =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = web
      val strict =
        settings.get().copy(weights = settings.get().weights.copy(minScore = EventMatcher.Weights.MinScore.lifted(5.0)))
      settings.set(strict)
      val first = links.links(EvidenceSamples.zzBattle.id).getOrElse(fail("links strict"))
      assertEquals(first.candidates, Vector.empty)
      settings.set(EvidenceSamples.linkSettings)
      val second = links.recompute(EvidenceSamples.zzBattle.id).getOrElse(fail("recompute"))
      assertEquals(second.candidates.map(_.citekey), Vector(Event.Citekey.lifted("zzvolc2004_ash")))
    }
