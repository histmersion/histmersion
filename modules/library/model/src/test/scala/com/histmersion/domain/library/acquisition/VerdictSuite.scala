package com.histmersion.domain.library.acquisition

import com.histmersion.util.nonempty.NonEmptyVector
import hearth.kindlings.optics.syntax.*
import java.time.{Clock, Duration, Instant, ZoneOffset}
import munit.FunSuite

final class VerdictSuite extends FunSuite:
  private def clock: Clock = Clock.fixed(Instant.parse("2026-12-06T10:00:00Z"), ZoneOffset.UTC)
  private def now: Worklist.Time = Worklist.Time.of(clock)
  private def settings: Verdict.Settings = Verdict.Settings(
    every = Duration.ofDays(7L),
    retry = Duration.ofHours(6L),
    giveUpChecks = Verdict.Failures(3),
    giveUpAfter = Duration.ofDays(14L)
  )
  private def generation: Attempt.Generation = Attempt.Generation("fixture-v1")
  private def issue: AcquisitionIssue = AcquisitionIssue(
    AcquisitionIssue.Group("Unclassified"),
    AcquisitionIssue.Kind("Unclassified"),
    AcquisitionIssue.Text("synthetic reply"),
    AcquisitionIssue.Value.Fields(
      Vector(AcquisitionIssue.Key("text") -> AcquisitionIssue.Value.Text(AcquisitionIssue.Text("synthetic reply")))
    )
  )
  private def attempt: Attempt = Attempt(
    now,
    Attempt.Trigger.Recheck,
    generation,
    Attempt.Outcome.NoCopy,
    Vector(Attempt.Answer(Attempt.Provider("fixture"), Attempt.Said.NotHeld, issue)),
    None
  )
  private def judge(attempts: Vector[Attempt]): Verdict =
    Verdict.of(Verdict.Identifier.Named, attempts, generation, settings, now)

  test("an identifier is required; a generation change or a legacy check makes an item unchecked"):
    assertEquals(
      Verdict.of(Verdict.Identifier.Missing, Vector(attempt), generation, settings, now),
      Verdict.NoIdentifier
    )
    assertEquals(judge(Vector.empty), Verdict.Unchecked(now))
    assertEquals(judge(Vector(attempt.modify(_.generation).setTo(Attempt.Generation("old")))), Verdict.Unchecked(now))
    assertEquals(
      judge(Vector(attempt.modify(_.outcome).setTo(Attempt.Outcome.Legacy(None, Attempt.Tries(2))))),
      Verdict.Unchecked(now)
    )

  test("an unreadable latest attempt makes an item unchecked, counts as one try and is never recordable"):
    val unreadable = attempt
      .modify(_.outcome)
      .setTo(Attempt.Outcome.Unreadable(Attempt.Word("recheck"), Attempt.Word("zq"), NonEmptyVector.one(issue)))
    assertEquals(judge(Vector(unreadable, attempt)), Verdict.Unchecked(now))
    assertEquals(Attempt.Tries.of(Vector(unreadable)), Attempt.Tries(1))
    assertEquals(unreadable.recordable, Left(NonEmptyVector.one(Attempt.Problem.Unrecordable)))
    assertEquals(attempt.recordable, Right(attempt))

  test("stored copies convert; legal misses wait; a lending copy waits for its owner"):
    assertEquals(
      judge(Vector(attempt.modify(_.outcome).setTo(Attempt.Outcome.Fetched(Attempt.Provider("fixture"))))),
      Verdict.Converting(Some(Attempt.Provider("fixture")))
    )
    assertEquals(
      judge(Vector(attempt.modify(_.outcome).setTo(Attempt.Outcome.Closed(Attempt.Citekey("synthetic2025"))))),
      Verdict.Converting(None)
    )
    assertEquals(judge(Vector(attempt)), Verdict.NoFreeCopy(Worklist.Time.plus(now, Duration.ofDays(7L))))
    val lending = attempt
      .modify(_.answers)
      .setTo(Vector(Attempt.Answer(Attempt.Provider("fixture"), Attempt.Said.LendingOnly, issue)))
    assertEquals(judge(Vector(lending)), Verdict.Borrow)

  test("bot refusal and refused scripts take precedence over failure; a known OA location asks for a manual download"):
    val challenge = attempt
      .modify(_.answers)
      .setTo(Vector(Attempt.Answer(Attempt.Provider("fixture"), Attempt.Said.BotChallenge, issue)))
      .modify(_.outcome)
      .setTo(Attempt.Outcome.Failed(NonEmptyVector.one(issue)))
    assertEquals(judge(Vector(challenge)), Verdict.ManualDownload(None))
    val url = Attempt.Url("https://example.org/copy")
    val oa = attempt.modify(_.oa).setTo(Some(Attempt.Oa(None, Some(url), None, Attempt.Scripts.Allowed)))
    assertEquals(judge(Vector(oa)), Verdict.ManualDownload(Some(url)))
    val refused = oa
      .modify(_.oa)
      .setTo(Some(Attempt.Oa(None, Some(url), None, Attempt.Scripts.Refused)))
      .modify(_.outcome)
      .setTo(Attempt.Outcome.Failed(NonEmptyVector.one(issue)))
    assertEquals(judge(Vector(refused)), Verdict.ManualDownload(Some(url)))

  test("unanswered, rate-limited, or wholly unasked attempts retry, then stop after the count or age threshold"):
    val failed = attempt
      .modify(_.answers)
      .setTo(Vector(Attempt.Answer(Attempt.Provider("fixture"), Attempt.Said.RateLimited, issue)))
    assertEquals(
      judge(Vector(failed)),
      Verdict.Retrying(Verdict.Failures(1), Worklist.Time.plus(now, Duration.ofHours(6L)), Vector(issue))
    )
    assertEquals(judge(Vector(failed, failed, failed)), Verdict.Stuck(Verdict.Failures(3), now, Vector(issue)))
    val old = failed
      .modify(_.attemptedAt)
      .setTo(Worklist.Time.of(Clock.fixed(clock.instant().minus(Duration.ofDays(14L)), ZoneOffset.UTC)))
    assertEquals(judge(Vector(failed, old)), Verdict.Stuck(Verdict.Failures(2), old.attemptedAt, Vector(issue)))
    assertEquals(judge(Vector(attempt.modify(_.answers).setTo(Vector.empty))).actor, Worklist.Actor.Agents)

  test("only the consecutive failures in the current generation contribute to a streak"):
    val failed = attempt.modify(_.outcome).setTo(Attempt.Outcome.Failed(NonEmptyVector.one(issue)))
    assertEquals(judge(Vector(failed, attempt, failed, failed)).actor, Worklist.Actor.Agents)
    val old = failed.modify(_.generation).setTo(Attempt.Generation("old"))
    assertEquals(judge(Vector(failed, old, old)).actor, Worklist.Actor.Agents)

  test("queue text recognises DOI and arXiv identifiers without treating arbitrary prose as an identifier"):
    assertEquals(Worklist.Text.identifier(Worklist.Text("Get doi:10.5555/example")), Verdict.Identifier.Named)
    assertEquals(Worklist.Text.identifier(Worklist.Text("arxiv:2301.12345v2")), Verdict.Identifier.Named)
    assertEquals(Worklist.Text.identifier(Worklist.Text("A synthetic atlas")), Verdict.Identifier.Missing)
