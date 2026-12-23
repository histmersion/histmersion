package com.histmersion
package domain.automation.agents

import domain.automation.agents.AgentTool.Contribution
import domain.automation.subjects.AgentRun
import domain.automation.workflows.Contributions
import kernel.Newtype
import util.database.SharedState
import util.http.Header

import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.time.{Clock, Duration, Instant, ZoneOffset}
import java.util.HexFormat
import java.util.SplittableRandom

import scala.caps.CapSet

final class AgentGatewaySuite extends FunSuite:
  private object Text extends Newtype[String, Pure]:
    def header(text: String): Header.Value = Header.Value.lift.carried(carry(text))

  private def seed = 11L
  private def everything: Set[Contribution.Read] = Contribution.Read.values.toSet
  private def arguments: Contribution.Arguments = Contribution.Arguments("{}")
  private def step: AgentRun.Step = AgentRun.Step(AgentRun.Id("run-1"), AgentRun.Step.Name("review"))

  final private class Fixture:
    val tokens: RunTokens =
      RunTokens(
        Clock.fixed(Instant.parse("2026-12-18T10:00:00Z"), ZoneOffset.UTC),
        SplittableRandom(seed),
        SharedState(Vector.empty)
      )
    private val replayed = SplittableRandom(seed)
    val gateway: AgentGateway[CapSet^{}] = AgentGateway(
      tokens,
      Contributions(
        workflows = Vector.empty,
        tools = AnsweringTool.contributed,
        definitions = AgentDefinition.bundled,
        managerKinds = Vector.empty,
        objectives = Vector.empty,
        effects = Vector.empty
      )
    )

    def bearer(definition: AgentDefinition.Name, reads: Set[Contribution.Read]): RunToken.Offered =
      val _ = tokens.issued(definition, step, reads, RunToken.Lifetime.of(Duration.ofMinutes(5)))
      drawn()

    def narrowed(definition: AgentDefinition.Name, offered: Vector[ToolName]): RunToken.Offered =
      val _ = tokens.scoped(
        definition,
        step,
        everything,
        RunToken.Lifetime.of(Duration.ofMinutes(5)),
        RunToken.Authority.unrestricted,
        RunToken.Tools.Offered(offered)
      )
      drawn()

    private def drawn(): RunToken.Offered =
      val text = "hmrt_" + Vector.fill(4)(HexFormat.of().toHexDigits(replayed.nextLong())).mkString
      RunToken.Offered.bearer(
        RunToken.Text.presented(Text.header(s"Bearer $text")).getOrElse(fail("the bearer header was refused"))
      )

  private def answers: Map[ToolName, Contribution.Answer] = Map(
    ToolName("get_source") -> Contribution.Answer("get_source answered"),
    ToolName("passages") -> Contribution.Answer("passages answered"),
    ToolName("search") -> Contribution.Answer("search answered"),
    ToolName("facets") -> Contribution.Answer("facets answered"),
    ToolName("neighbors") -> Contribution.Answer("neighbors answered"),
    ToolName("query") -> Contribution.Answer("query answered"),
    ToolName("get_article") -> Contribution.Answer("get_article answered"),
    ToolName("followups") -> Contribution.Answer("followups answered"),
    ToolName("check_edits") -> Contribution.Answer("check_edits answered"),
    ToolName("article_coverage") -> Contribution.Answer("article_coverage answered")
  )

  test("every one of the ten tools answers through the gateway, for each definition that is lent it"):
    val fixture = Fixture()
    val called = AgentDefinition.bundled.flatMap { definition =>
      val presented = fixture.bearer(definition.name, everything)
      assertEquals(
        fixture.gateway.listed(presented, RunToken.Path.Agent(definition.name)).map(_.map(_.name)),
        Right(definition.tools)
      )
      definition.tools.map { name =>
        assertEquals(
          fixture.gateway.called(presented, RunToken.Path.Shared, name, arguments),
          answers.get(name).toRight(fail("no answer")),
          definition.name
        )
        name
      }
    }
    assertEquals(called.toSet, answers.keySet)

  test("a tool the definition is not lent, or whose reads the token was not issued, is refused"):
    val fixture = Fixture()
    val writer = fixture.bearer(AgentDefinition.CompileWriter.name, everything)
    val missing = AgentDefinition.Probe.tools.filterNot(AgentDefinition.CompileWriter.tools.contains)
    assert(missing.nonEmpty)
    missing.foreach(name =>
      assertEquals(
        fixture.gateway.called(writer, RunToken.Path.Shared, name, arguments).left.map(_.head),
        Left(Toolbox.Refused.NotOffered(name, AgentDefinition.CompileWriter.tools)),
        name.toString
      )
    )
    val libraryOnly = Set(Contribution.Read.Library)
    val narrowed = fixture.bearer(AgentDefinition.ArticleFixer.name, libraryOnly)
    val (kept, withheld) = AgentDefinition.ArticleFixer.tools.partition(name =>
      AnsweringTool.contributed.exists(tool => tool.name == name && tool.reads.subsetOf(libraryOnly))
    )
    assert(withheld.nonEmpty && kept.nonEmpty)
    assertEquals(fixture.gateway.listed(narrowed, RunToken.Path.Shared).map(_.map(_.name)), Right(kept))
    withheld.foreach(name =>
      assertEquals(
        fixture.gateway.called(narrowed, RunToken.Path.Shared, name, arguments).left.map(_.head),
        Left(Toolbox.Refused.Withheld(name)),
        name.toString
      )
    )

  test("M3: the gateway lends only the tools the step offered, not every tool of the definition"):
    val fixture = Fixture()
    val all = AgentDefinition.ArticleFixer.tools
    assert(all.sizeIs > 1)
    val kept = all.take(1)
    val token = fixture.narrowed(AgentDefinition.ArticleFixer.name, kept)
    assertEquals(fixture.gateway.listed(token, RunToken.Path.Shared).map(_.map(_.name)), Right(kept))
    all
      .drop(1)
      .foreach(name =>
        assertEquals(
          fixture.gateway.called(token, RunToken.Path.Shared, name, arguments).left.map(_.head),
          Left(Toolbox.Refused.NotOffered(name, kept)),
          name.toString
        )
      )
    val first = kept.headOption.getOrElse(fail("no tool"))
    assertEquals(
      fixture.gateway.called(token, RunToken.Path.Shared, first, arguments),
      answers.get(first).toRight(fail("no answer"))
    )

  test("a token is bound to its step: revoked, it lends nothing"):
    val fixture = Fixture()
    val reader = fixture.bearer(AgentDefinition.Probe.name, everything)
    assert(fixture.gateway.listed(reader, RunToken.Path.Shared).isRight)
    fixture.tokens.revoked(step)
    assertEquals(
      fixture.gateway.called(reader, RunToken.Path.Shared, ToolName("get_source"), arguments).left.map(_.head),
      Left(RunToken.Refused.Unauthenticated)
    )

  test("another agent's path, an unknown token and an API key are refused before any tool is lent"):
    val fixture = Fixture()
    val reader = fixture.bearer(AgentDefinition.Probe.name, everything)
    assertEquals(
      fixture.gateway
        .listed(reader, RunToken.Path.Agent(AgentDefinition.CompileWriter.name))
        .left
        .map(_.head),
      Left(RunToken.Refused.OtherAgent(holder = AgentDefinition.Probe.name, asked = AgentDefinition.CompileWriter.name))
    )
    val forged = RunToken.Text.presented(Text.header("Bearer hmrt_0000")).map(RunToken.Offered.bearer)
    assertEquals(
      forged.map(fixture.gateway.listed(_, RunToken.Path.Shared).left.map(_.head)),
      Some(Left(RunToken.Refused.Unauthenticated))
    )
    assertEquals(RunToken.Text.presented(Text.header("Bearer hm_key_from_the_api_keys")), None)
    assertEquals(RunToken.Text.presented(Text.header("hmrt_without_a_scheme")), None)
    assertEquals(RunToken.Text.presented(Text.header("Bearer hmrt_")), None)
