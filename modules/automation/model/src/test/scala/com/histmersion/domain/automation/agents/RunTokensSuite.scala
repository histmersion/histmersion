package com.histmersion
package domain.automation.agents

import domain.automation.subjects.AgentRun
import domain.kernel.problem.Problems
import util.database.SharedState
import util.nonempty.NonEmptyVector
import util.runtime.Scope

import munit.FunSuite

import java.time.{Clock, Duration, Instant, ZoneId, ZoneOffset}
import java.util.HexFormat
import java.util.SplittableRandom
import java.util.concurrent.atomic.AtomicReference

final class RunTokensSuite extends FunSuite:
  final private class MovingClock(at: AtomicReference[Instant]) extends Clock:
    override def getZone: ZoneId = ZoneOffset.UTC
    override def withZone(zone: ZoneId): Clock = this
    override def instant(): Instant = at.get()

  final private class Fixture:
    private val now = AtomicReference(Instant.parse("2026-12-18T10:00:00Z"))
    val tokens = RunTokens(MovingClock(now), SplittableRandom(seed), SharedState(Vector.empty[RunToken]))
    private val replayed = SplittableRandom(seed)
    private val drawn: SharedState[Vector[String]] = SharedState(Vector.empty)

    def issued(definition: AgentDefinition.Name, at: AgentRun.Step, lifetime: RunToken.Lifetime): RunToken.Offered =
      val secret = tokens.issued(definition, at, reads, lifetime)
      val text = "hmrt_" + Vector.fill(4)(HexFormat.of().toHexDigits(replayed.nextLong())).mkString
      val _ = drawn.updateAndGet(_ :+ text)
      assert(secret.verifies(RunToken.Text.drawn(text))(_ == _), "the issued token is the seeded draw")
      assert(!secret.toString.contains("hmrt_"), secret.toString)
      RunToken.Offered.bearer(RunToken.Text.drawn(text))

    def scoped(authority: RunToken.Authority): RunToken.Offered =
      val secret = tokens.scoped(fixer, step, reads, minute, authority, RunToken.Tools.Definition)
      val text = "hmrt_" + Vector.fill(4)(HexFormat.of().toHexDigits(replayed.nextLong())).mkString
      assert(secret.verifies(RunToken.Text.drawn(text))(_ == _), "the scoped token is the seeded draw")
      RunToken.Offered.bearer(RunToken.Text.drawn(text))

    def texts: Vector[String] = drawn.get()

    def later(seconds: Long): Unit =
      val _ = now.updateAndGet(_.plusSeconds(seconds))

  private val seed = 7L
  private val step = AgentRun.Step(AgentRun.Id("run-1"), AgentRun.Step.Name("review"))
  private val otherStep = AgentRun.Step(AgentRun.Id("run-2"), AgentRun.Step.Name("review"))
  private val minute = RunToken.Lifetime.of(Duration.ofMinutes(1))
  private val reads = Set(AgentTool.Contribution.Read.Library)
  private val fixer = AgentDefinition.ArticleFixer.name
  private val skeptic = AgentDefinition.ArticleSkeptic.name
  private val unauthenticated = Left(NonEmptyVector.one(RunToken.Refused.Unauthenticated))

  test("an issued token admits its own agent on the shared and the agent's own path"):
    val fixture = Fixture()
    val offered = fixture.issued(fixer, step, minute)
    val admission = RunToken.Admission(fixer, step, reads)
    assertEquals(fixture.tokens.admitted(offered, RunToken.Path.Shared), Right(admission))
    assertEquals(fixture.tokens.admitted(offered, RunToken.Path.Agent(fixer)), Right(admission))

  test("a token of one agent is refused on another agent's path"):
    val fixture = Fixture()
    val offered = fixture.issued(fixer, step, minute)
    assertEquals(
      fixture.tokens.admitted(offered, RunToken.Path.Agent(skeptic)),
      Left(NonEmptyVector.one(RunToken.Refused.OtherAgent(holder = fixer, asked = skeptic)))
    )

  test("a token expires at the end of its lifetime"):
    val fixture = Fixture()
    val offered = fixture.issued(fixer, step, minute)
    fixture.later(59)
    assert(fixture.tokens.admitted(offered, RunToken.Path.Shared).isRight)
    fixture.later(1)
    assertEquals(fixture.tokens.admitted(offered, RunToken.Path.Shared), unauthenticated)

  test("a lifetime under one second lasts one second"):
    val fixture = Fixture()
    val offered = fixture.issued(fixer, step, RunToken.Lifetime.of(Duration.ZERO))
    assert(fixture.tokens.admitted(offered, RunToken.Path.Shared).isRight)
    fixture.later(1)
    assertEquals(fixture.tokens.admitted(offered, RunToken.Path.Shared), unauthenticated)

  test("revoking a step's tokens refuses them at once and keeps the other steps'"):
    val fixture = Fixture()
    val revoked = fixture.issued(fixer, step, minute)
    val kept = fixture.issued(skeptic, otherStep, minute)
    fixture.tokens.revoked(step)
    assertEquals(fixture.tokens.admitted(revoked, RunToken.Path.Shared), unauthenticated)
    assertEquals(
      fixture.tokens.admitted(kept, RunToken.Path.Shared),
      Right(RunToken.Admission(skeptic, otherStep, reads))
    )

  test("an admission carries the step it was issued for"):
    val fixture = Fixture()
    assertEquals(
      fixture.tokens.admitted(fixture.issued(fixer, step, minute), RunToken.Path.Shared),
      Right(RunToken.Admission(fixer, step, reads, RunToken.Tools.Definition))
    )

  test("L4: publishing re-checks the token's authority, whatever its own publishing step does"):
    val fixture = Fixture()
    val withdrawn = NonEmptyVector.one(RunToken.Refused.Unauthenticated)
    val offered = fixture.scoped(new RunToken.Authority:
      def admitted(reads: Set[AgentTool.Contribution.Read]): Either[Problems, Set[AgentTool.Contribution.Read]] =
        Left(withdrawn)
      override def publishing[A](reads: Set[AgentTool.Contribution.Read])(
          work: => Either[Problems, A]
      ): Either[Problems, A] = work)
    val published = SharedState(Vector.empty[String])
    assertEquals(
      fixture.tokens.publishing(offered, RunToken.Path.Shared) {
        val _ = published.updateAndGet(_ :+ "written")
        Right(())
      },
      unauthenticated
    )
    assertEquals(published.get(), Vector.empty)

  test("M1: publishing holds no token lock while its work runs, so other runs' tokens move meanwhile"):
    val fixture = Fixture()
    val offered = fixture.issued(fixer, step, minute)
    val other = fixture.issued(skeptic, otherStep, minute)
    val moved = fixture.tokens.publishing(offered, RunToken.Path.Shared) {
      Right(Scope.supervised {
        Scope
          .fork {
            fixture.tokens.revoked(otherStep)
            fixture.tokens.admitted(other, RunToken.Path.Shared)
          }
          .join()
      })
    }
    assertEquals(moved, Right(unauthenticated))

  test("M1: a token revoked while its publication runs refuses the answer"):
    val fixture = Fixture()
    val offered = fixture.issued(fixer, step, minute)
    assertEquals(
      fixture.tokens.publishing(offered, RunToken.Path.Shared) {
        fixture.tokens.revoked(step)
        Right(())
      },
      unauthenticated
    )

  test("an unknown or forged token is refused"):
    val fixture = Fixture()
    val _ = fixture.issued(fixer, step, minute)
    assertEquals(
      fixture.tokens.admitted(RunToken.Offered.bearer(RunToken.Text("hmrt_forged")), RunToken.Path.Shared),
      unauthenticated
    )

  test("tokens are distinct, carry the run-token shape, and no printed form reveals one"):
    val fixture = Fixture()
    val offered = Vector.fill(50)(fixture.issued(fixer, step, minute))
    assertEquals(fixture.texts.distinct.size, fixture.texts.size)
    fixture.texts.foreach(text => assert(text.matches("hmrt_[0-9a-f]{64}"), text))
    val printed = offered.head.toString + fixture.tokens.admitted(offered.head, RunToken.Path.Shared).toString
    assert(!printed.contains("hmrt_"), printed)
