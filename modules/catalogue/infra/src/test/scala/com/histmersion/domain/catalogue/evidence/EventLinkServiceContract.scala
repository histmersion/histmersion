package com.histmersion
package domain.catalogue.evidence

import domain.catalogue.events.Event
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems

import hearth.kindlings.optics.syntax.*

import java.util.concurrent.atomic.AtomicReference
import munit.FunSuite

abstract class EventLinkServiceContract extends FunSuite:
  protected def withSeeded[A](use: EventLinkService => A): A
  protected def withAttesting[A](use: EventLinkService => A): A
  protected def withFiltered[A](use: EventLinkService => A): A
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

  test("links returns stored candidates without recomputing when checked"):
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
        EventLinkService.Apply(EventLinkService.Recompute.Reuse, confirm = Vector.empty, reject = Vector.empty)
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

  private def apply(
      links: EventLinkService,
      id: Event.Id,
      confirm: Vector[Event.Citekey],
      reject: Vector[Event.Citekey]
  )(using Granted.CatalogueRead, Granted.CatalogueWrite): Either[Problems, EventLinkService.Result] =
    given Creator = web
    links.apply(id, EventLinkService.Apply(EventLinkService.Recompute.Reuse, confirm = confirm, reject = reject))

  test("confirm reads the source's text now, attests the passage naming the event and confirms the candidate"):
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
            candidate(EvidenceSamples.zzWar.id, ck, 0.9, Event.Candidate.Status.Proposed),
            candidate(EvidenceSamples.zzWar.id, other, 0.5, Event.Candidate.Status.Proposed)
          )
        )
        .getOrElse(fail("save"))
      val applied = apply(
        links,
        EvidenceSamples.zzWar.id,
        confirm = Vector(ck),
        reject = Vector(other, Event.Citekey("zznever"))
      )
        .getOrElse(fail("apply"))
      assertEquals(
        applied.attested.map(a =>
          (
            Event.Citekey.rawOf(a.citekey),
            Attestation.TargetId.rawOf(a.targetId),
            a.quote.map(Attestation.Quote.rawOf),
            a.charStart.map(Attestation.CharStart.rawOf),
            a.charEnd.map(Attestation.CharEnd.rawOf)
          )
        ),
        Vector(("zzhill1990_battle", "zz_war", Some("The Zzmarch war"), Some(25), Some(40)))
      )
      assertEquals(applied.refused, Vector.empty[EventLinkService.Refusal])
      assertEquals(applied.rejected, Vector(other))
      assertEquals(
        applied.links.candidates.map(c => (c.citekey, c.status)),
        Vector((ck, Event.Candidate.Status.Confirmed))
      )
      assertEquals(
        apply(links, EvidenceSamples.zzWar.id, confirm = Vector(ck), reject = Vector.empty).map(_.refused),
        Right(Vector(EventLinkService.Refusal.AlreadyAttests(ck)))
      )
    }

  test("confirm without a candidate adds one confirmed by hand; unknown sources and silent texts are refused"):
    withAttesting { links =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      val ck = Event.Citekey.lifted("zzhill1990_battle")
      val ash = Event.Citekey.lifted("zzvolc2004_ash")
      val applied = apply(
        links,
        EvidenceSamples.zzWar.id,
        confirm = Vector(Event.Citekey(" zzhill1990_battle "), ck, Event.Citekey("zznone2000"), ash),
        reject = Vector.empty
      ).getOrElse(fail("apply"))
      assertEquals(applied.attested.map(_.citekey), Vector(ck))
      assertEquals(
        applied.refused,
        Vector(
          EventLinkService.Refusal.NoSuchSource(Event.Citekey("zznone2000")),
          EventLinkService.Refusal.NoPassage(ash, Vector(Event.Candidate.Passage.Name("The Zzmarch war")))
        )
      )
      val byHand = applied.links.candidates.find(_.citekey == ck).getOrElse(fail("no candidate"))
      assertEquals(byHand.status, Event.Candidate.Status.Confirmed)
      assertEquals(byHand.reasons, Vector(Event.Candidate.Reason("confirmed by hand")))
      assertEquals(
        apply(links, EvidenceSamples.zzBattle.id, confirm = Vector(Event.Citekey("zzold_ash")), reject = Vector.empty)
          .map(_.refused),
        Right(Vector(EventLinkService.Refusal.AlreadyAttests(ash)))
      )
    }

  test("events to check follow the selection, the source filter and the catalogue-first order"):
    withFiltered { links =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = web
      assertEquals(
        links.eventsToCheck(EventLinkService.Selection.All, None, None, Event.Query()),
        Right(Vector(EvidenceSamples.gvp.id, EvidenceSamples.zzBattle.id, EvidenceSamples.zzWar.id))
      )
      assertEquals(
        links.eventsToCheck(
          EventLinkService.Selection.All,
          None,
          Some(EventLinkService.Limit(1)),
          Event.Query()
        ),
        Right(Vector(EvidenceSamples.gvp.id))
      )
      val ash = Event.Query(filter = Event.Query.Filter(q = Some(Event.Query.Filter.Q("Ash"))))
      assertEquals(
        links.eventsToCheck(EventLinkService.Selection.All, None, None, ash),
        Right(Vector(EvidenceSamples.zzBattle.id))
      )
      val _ = links.recompute(EvidenceSamples.gvp.id).getOrElse(fail("recompute"))
      assertEquals(
        links.eventsToCheck(EventLinkService.Selection.Due, None, None, Event.Query()),
        Right(Vector(EvidenceSamples.zzBattle.id, EvidenceSamples.zzWar.id))
      )
      assertEquals(
        links.eventsToCheck(EventLinkService.Selection.Due, Some(Event.Id("zz_ash")), None, Event.Query()),
        Right(Vector(EvidenceSamples.gvp.id))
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
            recompute = EventLinkService.Recompute.Recompute,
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
      assertEquals(applied.refused, Vector.empty[EventLinkService.Refusal])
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
        settings.get().modify(_.weights.minScore).setTo(EventMatcher.Weights.MinScore.lifted(5.0))
      settings.set(strict)
      val first = links.links(EvidenceSamples.zzBattle.id).getOrElse(fail("links strict"))
      assertEquals(first.candidates, Vector.empty)
      settings.set(EvidenceSamples.linkSettings)
      val second = links.recompute(EvidenceSamples.zzBattle.id).getOrElse(fail("recompute"))
      assertEquals(second.candidates.map(_.citekey), Vector(Event.Citekey.lifted("zzvolc2004_ash")))
    }
