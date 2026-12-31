package com.histmersion
package server

import domain.automation.agents.{AgentDefinition, RunService, RunStarters, RunState, RunToken, ToolName}
import domain.automation.agents.generation.AgentGeneration
import domain.automation.models.{Answer, Message, ModelRef, ModelStep, PluginStepClient, ToolLoop}
import domain.kernel.creator.Creator
import domain.kernel.entity.IdSource
import domain.kernel.principal.Principal
import kernel.Secret
import plugin.api.{AiRuntime, Http}
import util.http.Header
import util.jobs.RunJobs
import util.runtime.Live

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}
import java.util.concurrent.atomic.AtomicReference

final class RunWholeSuite extends FunSuite:
  private def settings(url: AgentGeneration.Url): AgentGeneration = AgentGeneration.served(
    AgentGeneration.Served(publicUrl = url, agentMcp = AgentGeneration.Url("")),
    claudeMod = AgentGeneration.Mod.On,
    interactiveMod = AgentGeneration.Mod.Off,
    AgentGeneration.Tokens(30000),
    AgentGeneration.CodexBase.Lean,
    homepage = AgentGeneration.Url("https://example.test"),
    AgentGeneration.Author("Histmersion"),
    opencodeSchema = AgentGeneration.Url("https://opencode.test/schema.json")
  )

  test("the production whole-step adapter signs MCP only at transport and reads reloaded endpoints"):
    val settingsNow = AtomicReference(settings(AgentGeneration.Url("http://first.test")))
    val live = new Live[AgentGeneration]:
      def current: AgentGeneration = settingsNow.get()
    val whole = RunWhole(live)
    val hidden = Secret(
      RunToken.Text.presented(Header.Value("Bearer hmrt_fixture")).getOrElse(fail("the fixture token is malformed"))
    )
    val known = Vector(ToolName("get_source"))
    def request: ModelStep =
      whole.request(AgentDefinition.EnrichFindings.name, known = known, offered = Vector.empty, hidden)
    def transported(step: ModelStep): AiRuntime.Step = PluginStepClient.request(
      ModelRef(ModelRef.Provider("claude-code"), ModelRef.Model("sonnet")),
      ModelStep.Request(
        ToolLoop.System("SYSTEM"),
        Message.Text("prompt"),
        Vector.empty,
        Answer.Shape(Answer.Schema("{}"), None),
        ToolLoop.MaxTokens(128),
        ToolLoop.Iteration(3),
        step
      )
    )
    val initial = request
    assert(!initial.toString.contains("hmrt_fixture"))
    assertEquals(initial.known, known)
    assertEquals(initial.role, Some(ModelStep.Role("enrich-findings")))
    assertEquals(initial.builtins, Vector.empty)
    assertEquals(transported(initial).mcp.map(_.token), Some(AiRuntime.Step.Mcp.Token("hmrt_fixture")))
    assertEquals(transported(initial).mcp.map(_.url), Some(Http.Url("http://first.test/mcp/agent")))
    settingsNow.set(settings(AgentGeneration.Url("http://second.test")))
    assertEquals(transported(request).mcp.map(_.url), Some(Http.Url("http://second.test/mcp/agent")))
    assertEquals(transported(request).quota, Some(Http.Url("http://second.test/api/agents/quota/claude")))

  test("authorization uses the stored starter independently of attribution and refuses a missing identity"):
    val clock = Clock.fixed(Instant.parse("2026-12-20T12:00:00Z"), ZoneOffset.UTC)
    val record = RunService.Record(
      RunJobs.Row(
        IdSource.counting(clock.instant()).next[RunJobs.Row](),
        RunJobs.Status("queued"),
        RunJobs.Pipeline("scripted"),
        RunJobs.Target("fixture"),
        RunJobs.Document("{}"),
        RunJobs.Dry.Yes,
        Creator.Manual(Creator.Part.Known(Creator.Surface.Rest)),
        created = RunJobs.Stamp.now(clock),
        updated = RunJobs.Stamp.now(clock),
        starter = Some(Principal.Local)
      ),
      RunState.Queued
    )
    val starters = RunStarters(Vector.empty)
    assertEquals(starters.starter(record), Right(Principal.Local))
    assertEquals(starters.starter(record.modify(_.row.creator).setTo(Creator.unrecorded)), Right(Principal.Local))
    assertEquals(starters.starter(record.modify(_.row.starter).setTo(None)), Right(Principal.Local))
    assert(
      starters
        .starter(
          record
            .modify(_.row.starter)
            .setTo(None)
            .modify(_.row.specification.manager)
            .setTo(Some(RunJobs.Manager("gone")))
        )
        .isLeft
    )
    assert(starters.starter(record.modify(_.row.starter).setTo(Some(Principal.Anonymous))).isLeft)
    val automated = Creator.Automated(
      Creator.Part.Unrecorded,
      Creator.Part.Unrecorded,
      Creator.Part.Known(Creator.Agent.Code),
      Creator.Part.Known(Creator.Surface.Internal)
    )
    assertEquals(starters.starter(record.modify(_.row.creator).setTo(automated)), Right(Principal.Local))
