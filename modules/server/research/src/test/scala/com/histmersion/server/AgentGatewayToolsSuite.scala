package com.histmersion
package server

import domain.automation.agents.{AgentDefinition, AgentGateway, RunToken, RunTokens, Toolbox}
import domain.automation.agents.AgentTool.Contribution
import domain.automation.subjects.AgentRun
import domain.kernel.problem.Problems
import kernel.Newtype
import kernel.boundary.text.Show.shown
import util.database.SharedState
import util.http.Header

import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.time.{Clock, Duration, Instant, ZoneOffset}
import java.util.{HexFormat, SplittableRandom}

final class AgentGatewayToolsSuite extends FunSuite:
  private object Text extends Newtype[String, Pure]:
    def header(text: String): Header.Value = Header.Value.lift.carried(carry(text))
    def arguments(text: String): Contribution.Arguments = Contribution.Arguments.lift.carried(carry(text))

  private def seed = 23L
  private def everything: Set[Contribution.Read] = Contribution.Read.values.toSet
  private def step: AgentRun.Step = AgentRun.Step(AgentRun.Id("run-gateway"), AgentRun.Step.Name("read"))

  private def arguments: Map[String, String] = Map(
    "get_source" -> """{"citekey":"zz_absent"}""",
    "passages" -> """{"citekey":"zz_absent","query":"dragon"}""",
    "search" -> """{"query":"dragon","limit":3}""",
    "facets" -> """{"field":"tags"}""",
    "neighbors" -> """{"citekey":"zz_absent"}""",
    "query" -> """{"sql":"SELECT 1"}""",
    "get_article" -> """{"slug":"zz_absent"}""",
    "followups" -> """{"id":"10.0000/zz-absent","limit":1}""",
    "check_edits" -> """{"slug":"zz_absent"}""",
    "article_coverage" -> """{"slug":"zz_absent"}"""
  )

  private def gatewayRefusal(problems: Problems): Boolean =
    problems.toVector.exists {
      case _: Toolbox.Refused      => true
      case _: RunToken.Refused     => true
      case _: AgentGateway.Refused => true
      case _                       => false
    }

  test("each of the ten registered tools is reached through the gateway with its definition's run token"):
    val composition = TestResearchComposition(TestResearchDefaults.bundled, Vector.empty, TestResearchDefaults.owner)
    val tokens =
      RunTokens(
        Clock.fixed(Instant.parse("2026-12-18T10:00:00Z"), ZoneOffset.UTC),
        SplittableRandom(seed),
        SharedState(Vector.empty)
      )
    val replayed = SplittableRandom(seed)
    val registry: AgentRegistry^ = composition.agentRegistryWith(None)
    val gateway = AgentGateway(tokens, registry.contributions)
    val reached = AgentDefinition.bundled.flatMap { definition =>
      val _ = tokens.issued(definition.name, step, everything, RunToken.Lifetime.of(Duration.ofMinutes(5)))
      val drawn = "hmrt_" + Vector.fill(4)(HexFormat.of().toHexDigits(replayed.nextLong())).mkString
      val presented = RunToken.Offered.bearer(
        RunToken.Text.presented(Text.header(s"Bearer $drawn")).getOrElse(fail("the bearer header was refused"))
      )
      definition.tools.map { name =>
        val answer = gateway.called(
          presented,
          RunToken.Path.Agent(definition.name),
          name,
          Text.arguments(arguments.getOrElse(name.shown, "{}"))
        )
        assert(answer.left.forall(problems => !gatewayRefusal(problems)), s"${name.shown}: ${answer.toString}")
        name.shown
      }
    }
    assertEquals(reached.toSet, arguments.keySet)
