package com.histmersion.domain.library.acquisition

import com.histmersion.domain.kernel.creator.Creator
import com.histmersion.domain.kernel.grant.Granted
import com.histmersion.util.nonempty.NonEmptyVector
import hearth.kindlings.optics.syntax.*
import java.time.{Clock, Instant, ZoneOffset}
import munit.FunSuite

abstract class AttemptServiceContract extends FunSuite:
  protected def withServices[A](clock: Clock)(
      use: (WorklistService, AttemptService) => Granted.LibraryWrite ?=> A
  ): A
  private def clock: Clock = Clock.fixed(Instant.parse("2026-12-06T10:15:30Z"), ZoneOffset.UTC)
  private def item: Worklist.Added = Worklist.Added(
    Worklist.Text("Get 10.5555/example"),
    None,
    Worklist.Status.Open,
    None,
    None,
    None,
    None,
    Creator.Manual(Creator.Part.Unrecorded)
  )
  private def issue: AcquisitionIssue = AcquisitionIssue(
    AcquisitionIssue.Group("NotFound"),
    AcquisitionIssue.Kind("Upstream"),
    AcquisitionIssue.Text("synthetic upstream reply"),
    AcquisitionIssue.Value.Fields(
      Vector(
        AcquisitionIssue.Key("text") -> AcquisitionIssue.Value.Text(AcquisitionIssue.Text("synthetic upstream reply"))
      )
    )
  )
  private def attempt: Attempt = Attempt(
    Worklist.Time.of(clock),
    Attempt.Trigger.Recheck,
    Attempt.Generation("fixture-v1"),
    Attempt.Outcome.NoCopy,
    Vector(Attempt.Answer(Attempt.Provider("fixture"), Attempt.Said.NotHeld, issue)),
    None
  )

  test("every outcome, trigger, provider answer and OA fact survives a store read"):
    withServices(clock) { (worklist, service) =>
      val added = worklist.add(item).getOrElse(fail("add"))
      val outcomes = Vector[Attempt.Outcome](
        Attempt.Outcome.Closed(Attempt.Citekey("synthetic2025")),
        Attempt.Outcome.Fetched(Attempt.Provider("fixture")),
        Attempt.Outcome.NoCopy,
        Attempt.Outcome.Failed(NonEmptyVector.one(issue)),
        Attempt.Outcome.Legacy(Some(Attempt.LegacyNote("old synthetic check")), Attempt.Tries(3))
      )
      val all = outcomes.zipWithIndex.map { (outcome, index) =>
        val at = Worklist.Time.of(Clock.fixed(clock.instant().plusSeconds(index.toLong), ZoneOffset.UTC))
        val current = attempt
          .modify(_.attemptedAt)
          .setTo(at)
          .modify(_.outcome)
          .setTo(outcome)
          .modify(_.trigger)
          .setTo(outcome match
            case Attempt.Outcome.Legacy(_, _) => Attempt.Trigger.Legacy
            case Attempt.Outcome.Closed(_) | Attempt.Outcome.Fetched(_) | Attempt.Outcome.NoCopy |
                Attempt.Outcome.Failed(_) | Attempt.Outcome.Unreadable(_, _, _) =>
              Attempt.Trigger.Recheck)
          .modify(_.oa)
          .setTo(
            Some(
              Attempt.Oa(
                Some(Attempt.Status("gold")),
                Some(Attempt.Url("https://example.org/copy")),
                Some(Attempt.Licence("cc-by")),
                Attempt.Scripts.Refused
              )
            )
          )
        assertEquals(service.record(added.id, current, Attempt.Kept(20)), Right(()))
        current
      }
      assertEquals(service.of(Vector(added.id)), Right(Map(added.id -> all.reverse)))
    }

  test("equal-time attempts have a stable newest-first order and retention is applied after sorting"):
    withServices(clock) { (worklist, service) =>
      val added = worklist.add(item).getOrElse(fail("add"))
      val first = attempt
      val second = attempt.modify(_.generation).setTo(Attempt.Generation("fixture-v2"))
      val older =
        attempt
          .modify(_.attemptedAt)
          .setTo(Worklist.Time.of(Clock.fixed(clock.instant().minusSeconds(1L), ZoneOffset.UTC)))
      assertEquals(service.record(added.id, first, Attempt.Kept(2)), Right(()))
      assertEquals(service.record(added.id, second, Attempt.Kept(2)), Right(()))
      assertEquals(service.record(added.id, older, Attempt.Kept(2)), Right(()))
      assertEquals(service.of(Vector(added.id)), Right(Map(added.id -> Vector(second, first))))
    }

  test("an answer and a found copy from a fetcher no plugin registers read back as written"):
    withServices(clock) { (worklist, service) =>
      val added = worklist.add(item).getOrElse(fail("add"))
      val gone = attempt
        .modify(_.answers)
        .setTo(Vector(Attempt.Answer(Attempt.Provider("zq-gone"), Attempt.Said.NotHeld, issue)))
        .modify(_.outcome)
        .setTo(Attempt.Outcome.Fetched(Attempt.Provider("zq-gone")))
      assertEquals(service.record(added.id, gone, Attempt.Kept(20)), Right(()))
      assertEquals(service.of(Vector(added.id)), Right(Map(added.id -> Vector(gone))))
    }

  test("an attempt read as unreadable is never recorded back"):
    withServices(clock) { (worklist, service) =>
      val added = worklist.add(item).getOrElse(fail("add"))
      val unreadable = attempt
        .modify(_.outcome)
        .setTo(
          Attempt.Outcome.Unreadable(Attempt.Word("recheck"), Attempt.Word("zq-word"), NonEmptyVector.one(issue))
        )
      assertEquals(
        service.record(added.id, unreadable, Attempt.Kept(20)),
        Left(NonEmptyVector.one(Attempt.Problem.Unrecordable))
      )
      assertEquals(service.of(Vector(added.id)), Right(Map.empty))
    }

  test("missing items refuse an attempt and removal makes retained history unreachable"):
    withServices(clock) { (worklist, service) =>
      assert(service.record(Worklist.Id(9999), attempt, Attempt.Kept(20)).isLeft)
      val added = worklist.add(item).getOrElse(fail("add"))
      assertEquals(service.record(added.id, attempt, Attempt.Kept(20)), Right(()))
      val _ = worklist.remove(added.id).getOrElse(fail("remove"))
      assertEquals(service.of(Vector(added.id)), Right(Map.empty))
    }
