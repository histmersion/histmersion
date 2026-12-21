package com.histmersion
package domain.automation.agents

import domain.automation.subjects.AgentRun
import domain.kernel.principal.Principal
import operations.grant.{Authorizer, Grant}
import util.database.SharedState

import munit.FunSuite

import java.time.{Clock, Duration, Instant, ZoneId, ZoneOffset}
import java.util.{HexFormat, SplittableRandom}
import java.util.concurrent.atomic.AtomicReference

final class RunTokensClockSuite extends FunSuite:
  test("issue lends the starter's reads through the step limit and grace; leaving revokes every tool"):
    val at = AtomicReference(Instant.parse("2026-12-20T12:00:00Z"))
    val clock = new Clock:
      def getZone: ZoneId = ZoneOffset.UTC
      override def withZone(zone: ZoneId): Clock = this
      def instant(): Instant = at.get()
    val random = SplittableRandom(7L)
    val replay = SplittableRandom(7L)
    val offered = RunToken.Offered.bearer(
      RunToken.Text.drawn("hmrt_" + Vector.fill(4)(HexFormat.of().toHexDigits(replay.nextLong())).mkString)
    )
    val tokens = RunTokens(clock, random, SharedState(Vector.empty))
    val permissions = AtomicReference(Set(Grant.LibraryRead.name, Grant.MediaRead.name))
    val authorizer = Authorizer(new Authorizer.Policy:
      def permits(principal: Principal): Set[Grant.Name] = permissions.get())
    val step = AgentRun.Step(AgentRun.Id("run"), AgentRun.Step.Name("classify"))
    val issuer = StepTokens(tokens, authorizer, RunToken.Grace.of(Duration.ofSeconds(60)))
    issuer.lending(Principal.Local, AgentDefinition.ArticleFixer.name, step, Duration.ofSeconds(30)) { _ =>
      assertEquals(
        tokens.admitted(offered, RunToken.Path.Shared).map(_.reads),
        Right(Set(AgentTool.Contribution.Read.Library, AgentTool.Contribution.Read.Media))
      )
      val _ = at.updateAndGet(_.plusSeconds(30))
      assert(tokens.admitted(offered, RunToken.Path.Shared).isRight)
      permissions.set(Set(Grant.MediaRead.name, Grant.CatalogueRead.name))
      assertEquals(
        tokens.admitted(offered, RunToken.Path.Shared).map(_.reads),
        Right(Set(AgentTool.Contribution.Read.Media))
      )
      val _ = at.updateAndGet(_.plusSeconds(59))
      assert(tokens.admitted(offered, RunToken.Path.Shared).isRight)
    }
    assert(tokens.admitted(offered, RunToken.Path.Shared).isLeft)

  test("an exceptional step revokes its token too"):
    val clock = Clock.fixed(Instant.parse("2026-12-20T12:00:00Z"), ZoneOffset.UTC)
    val tokens = RunTokens(clock, SplittableRandom(1L), SharedState(Vector.empty))
    val replay = SplittableRandom(1L)
    val offered = RunToken.Offered.bearer(
      RunToken.Text.drawn("hmrt_" + Vector.fill(4)(HexFormat.of().toHexDigits(replay.nextLong())).mkString)
    )
    val authorizer = Authorizer(new Authorizer.Policy:
      def permits(principal: Principal): Set[Grant.Name] = Set(Grant.LibraryRead.name))
    val step = AgentRun.Step(AgentRun.Id("run"), AgentRun.Step.Name("classify"))
    val issuer = StepTokens(tokens, authorizer, RunToken.Grace.of(Duration.ofSeconds(60)))
    val _ = intercept[IllegalStateException] {
      issuer.lending(Principal.Local, AgentDefinition.ArticleFixer.name, step, Duration.ofSeconds(30)) { _ =>
        throw IllegalStateException("scripted crash")
      }
    }
    assert(tokens.admitted(offered, RunToken.Path.Shared).isLeft)
