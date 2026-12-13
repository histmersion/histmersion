package com.histmersion
package domain.library.acquisition

import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.paging.Paging
import domain.kernel.time.Year
import kernel.Newtype
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.time.{Clock, Instant, LocalDate, ZoneOffset}

abstract class CandidateServiceContract extends FunSuite:
  protected def withService[A](clock: Clock)(use: CandidateService => Granted.LibraryWrite ?=> A): A
  private def clock: Clock = Clock.fixed(Instant.parse("2026-12-06T10:15:30Z"), ZoneOffset.UTC)
  private def candidate: Candidate = Candidate(
    Candidate.Id(0L),
    Worklist.Goal("a4-goal"),
    Candidate.Doi("10.5555/EXAMPLE"),
    Candidate.Title("A synthetic study"),
    Some(Year(2025L)),
    Vector(Candidate.Author("Synthetic Author")),
    Some(Candidate.Venue("Fixture Journal")),
    None,
    Candidate.OpenAccess.Closed,
    None,
    Vector(Candidate.FoundBy("openalex query example")),
    Candidate.State.New,
    firstSeen = Worklist.Time.of(clock),
    lastSeen = Worklist.Time.of(clock),
    Creator.Manual(Creator.Part.Unrecorded)
  )
  private def asked(state: Candidate.State): CandidateService.Asked =
    CandidateService.Asked(None, state, Paging.Size(200), Candidate.Offset.start)

  test("rediscovery preserves id, metadata, state, firstSeen and creator while merging evidence"):
    withService(clock) { service =>
      val first = service.upsert(candidate).getOrElse(fail("upsert"))
      assertEquals(first.doi, Candidate.Doi("10.5555/example"))
      assertEquals(service.mark(Vector(first.id, first.id), Candidate.State.Seen), Right(Candidate.Count(1)))
      val fresh = candidate
        .modify(_.title)
        .setTo(Candidate.Title("Changed title"))
        .modify(_.foundBy)
        .setTo(Vector(Candidate.FoundBy("crossref query example")))
        .modify(_.isOa)
        .setTo(Candidate.OpenAccess.Open)
        .modify(_.abstractText)
        .setTo(Some(Candidate.Abstract("A synthetic abstract.")))
      val again = service.upsert(fresh).getOrElse(fail("rediscovery"))
      assertEquals(again.id, first.id)
      assertEquals(again.title, first.title)
      assertEquals(again.firstSeen, first.firstSeen)
      assertEquals(again.creator, first.creator)
      assertEquals(again.state, Candidate.State.Seen)
      assertEquals(again.isOa, Candidate.OpenAccess.Open)
      assertEquals(again.abstractText, fresh.abstractText)
      assertEquals(again.foundBy, (first.foundBy ++ fresh.foundBy).distinct.sorted)
      val closedAgain = service.upsert(candidate).getOrElse(fail("rediscovery"))
      assertEquals(closedAgain.isOa, Candidate.OpenAccess.Open)
      assertEquals(closedAgain.abstractText, again.abstractText)
      assertEquals(service.list(asked(Candidate.State.New)).map(_.candidates), Right(Vector.empty))
      assertEquals(service.dois(first.goal), Right(Set(first.doi)))
    }

  test("counts include every state; marks count distinct existing ids including unchanged states"):
    withService(clock) { service =>
      val first = service.upsert(candidate).getOrElse(fail("upsert"))
      val second =
        service.upsert(candidate.modify(_.doi).setTo(Candidate.Doi("10.5555/second"))).getOrElse(fail("upsert"))
      assertEquals(
        service.mark(Vector(first.id, Candidate.Id(9999L), first.id), Candidate.State.Dismissed),
        Right(Candidate.Count(1))
      )
      assertEquals(service.mark(Vector(first.id), Candidate.State.Dismissed), Right(Candidate.Count(1)))
      assertEquals(service.mark(Vector.empty, Candidate.State.Queued), Right(Candidate.Count(0)))
      val page = service.list(asked(Candidate.State.New)).getOrElse(fail("list"))
      assertEquals(page.candidates, Vector(second))
      assertEquals(
        page.counts,
        Vector(
          CandidateService.Count(Candidate.State.New, Candidate.Count(1)),
          CandidateService.Count(Candidate.State.Dismissed, Candidate.Count(1))
        )
      )
    }

  test("pagination is stable by id and another goal has independent candidates"):
    withService(clock) { service =>
      val first = service.upsert(candidate).getOrElse(fail("upsert"))
      val second = service.upsert(candidate.modify(_.goal).setTo(Worklist.Goal("a4-other"))).getOrElse(fail("upsert"))
      val page = service
        .list(CandidateService.Asked(None, Candidate.State.New, Paging.Size(1), Candidate.Offset.start))
        .getOrElse(fail("list"))
      assertEquals(page.candidates, Vector(first))
      assert(page.next.isDefined)
      val next = service
        .list(CandidateService.Asked(None, Candidate.State.New, Paging.Size(1), page.next.getOrElse(fail("next"))))
        .getOrElse(fail("list"))
      assertEquals(next.candidates, Vector(second))
      assertEquals(next.next, None)
      assertEquals(
        service
          .list(CandidateService.Asked(Some(first.goal), Candidate.State.New, Paging.Size(200), Candidate.Offset.start))
          .map(_.candidates),
        Right(Vector(first))
      )
    }

  test("a failed watch keeps its watermark; success clears its error; watches have a deterministic order"):
    withService(clock) { service =>
      val key = Candidate.WatchKey(
        Worklist.Goal("a4-goal"),
        Candidate.WatchKind.Query,
        Candidate.Subject("synthetic query"),
        Candidate.Index("openalex")
      )
      val first = service
        .record(
          Candidate.Watch(key, Some(LocalDate.parse("2026-12-05")), None, None, Candidate.Count(2), candidate.creator)
        )
        .getOrElse(fail("watch"))
      val why = AcquisitionIssue(
        AcquisitionIssue.Group("Upstream"),
        AcquisitionIssue.Kind("Unasked"),
        AcquisitionIssue.Text("fixture unavailable"),
        AcquisitionIssue.Value.Fields(
          Vector(
            AcquisitionIssue.Key("text") -> AcquisitionIssue.Value.Text(AcquisitionIssue.Text("fixture unavailable"))
          )
        )
      )
      val failed = service
        .record(
          first
            .modify(_.watermark)
            .setTo(None)
            .modify(_.lastError)
            .setTo(Some(NonEmptyVector.one(why)))
            .modify(_.lastFound)
            .setTo(Candidate.Count(0))
        )
        .getOrElse(fail("watch"))
      assertEquals(failed.watermark, first.watermark)
      assertEquals(failed.lastError, Some(NonEmptyVector.one(why)))
      val recovered = service
        .record(failed.modify(_.watermark).setTo(Some(LocalDate.parse("2026-12-06"))).modify(_.lastError).setTo(None))
        .getOrElse(fail("watch"))
      assertEquals(recovered.lastError, None)
      assertEquals(service.watches(key.goal), Right(Vector(recovered)))
      assertEquals(service.watches(Worklist.Goal("a4-other")), Right(Vector.empty))
    }

  test("watch keys and merged provenance use the same Unicode order under a linguistic collation"):
    withService(clock) { service =>
      val subjects = Vector("z", "é", "a", "A", "-", "\uE000", "𐀀").map(Text.of)
      val ordered = Vector("-", "A", "a", "z", "é", "\uE000", "𐀀").map(Text.of)
      val key = Candidate.WatchKey(
        candidate.goal,
        Candidate.WatchKind.Query,
        Candidate.Subject("same"),
        Candidate.Index("openalex")
      )
      subjects.foreach { subject =>
        subjects.foreach { index =>
          val _ = service
            .record(
              Candidate.Watch(
                Candidate.WatchKey(
                  key.goal,
                  key.kind,
                  Candidate.Subject.lift.carried(subject),
                  Candidate.Index.lift.carried(index)
                ),
                None,
                None,
                None,
                Candidate.Count(0),
                candidate.creator
              )
            )
            .getOrElse(fail("watch"))
        }
      }
      val watches: Vector[Candidate.Watch] =
        service.watches(candidate.goal).fold(problems => fail(problems.toString), identity)
      assertEquals(
        watches.map(_.key),
        ordered.flatMap { subject =>
          ordered.map { index =>
            Candidate.WatchKey(
              key.goal,
              key.kind,
              Candidate.Subject.lift.carried(subject),
              Candidate.Index.lift.carried(index)
            )
          }
        }
      )
      val first = service
        .upsert(candidate.modify(_.foundBy).setTo(subjects.map(Candidate.FoundBy.lift.carried(_))))
        .getOrElse(fail("candidate"))
      assertEquals(first.foundBy, subjects.map(Candidate.FoundBy.lift.carried(_)))
      val again = service
        .upsert(candidate.modify(_.foundBy).setTo(subjects.reverse.map(Candidate.FoundBy.lift.carried(_))))
        .getOrElse(fail("rediscovery"))
      assertEquals(again.foundBy, ordered.map(Candidate.FoundBy.lift.carried(_)))
    }

  private object Text extends Newtype[String, Pure]:
    def of(text: String): T = carry(text)
