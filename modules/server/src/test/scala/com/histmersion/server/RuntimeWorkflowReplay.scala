package com.histmersion
package server

import domain.automation.agents.{
  AgentDefinition,
  AgentRole,
  Engine,
  Lease,
  RunService,
  RunState,
  StepAttempt,
  StepState
}
import domain.automation.agents.generation.{Canonical, CanonicalFiles}
import domain.automation.approvals.{ApprovalSettlement, DecisionPolicy, StoredProposals}
import domain.automation.models.{
  Allowance,
  Chain,
  Message,
  ModelClient,
  ModelClients,
  ModelRef,
  ModelSettings,
  ModelStep,
  ModelTurn,
  PlanPool,
  PlanReading,
  Price,
  Spend,
  Spending,
  ToolLoop,
  Usage
}
import domain.catalogue.gazetteer.Geocode
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import domain.library.Citekey
import domain.library.acquisition.{Assessment, Discovery, Scholarly, Work}
import domain.library.sources.{Body, Source}
import domain.library.workflows.{Enrichment, EnrichmentCheck, EnrichSource}
import kernel.Newtype
import kernel.boundary.text.Show.shown
import operations.grant.{Authorizer, Grant}
import util.database.SharedState
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector
import util.runtime.Live

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.Assertions

import java.time.Duration
import java.util.concurrent.atomic.AtomicInteger

object RuntimeWorkflowReplay extends Assertions:
  enum Scenario derives CanEqual:
    case PlanLimit, ProviderFailure, PromptRole, ResetResume, AllowanceSpent

  private def key = Citekey("zqruntime2019_tin")
  private def first = ModelRef(ModelRef.Provider("claude-code"), ModelRef.Model("sonnet"))
  private def second = ModelRef(ModelRef.Provider("local"), ModelRef.Model("scripted"))
  private given Creator = Creator.Manual(Creator.Part.Known(Creator.Surface.Rest))
  private inline given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
  private def value[A](result: Either[Problems, A]): A = result.fold(problems => fail(problems.toString), identity)

  def verify(world: CurrencyWorkflowContract.World, scenario: Scenario): Unit =
    val before = value(
      world.sources.put(
        key,
        ApprovalEffectsContract.source
          .modify(_.title)
          .setTo(Source.Title("Bronze Age tin"))
          .modify(_.year)
          .setTo(Some(Year(2019L)))
          .modify(_.body)
          .setTo(
            Some(
              Body.Text(
                "# Introduction\n\nTin was essential for bronze. The Uluburun ship carried ten tons of copper and one ton of tin.\n"
              )
            )
          ),
        summon[Creator]
      )
    )
    val authorizer = Authorizer(new Authorizer.Policy:
      def permits(principal: Principal): Set[Grant.Name] =
        if principal == Principal.Local then Grant.all.map(_.name).toSet else Set.empty)
    val composition = TestComposition(LibraryOracleServer.bundled, Vector.empty, TestComposition.owner).serving(
      world.sources,
      world.findings,
      world.citations,
      storedMediaTransactions = Some(world.transaction),
      search = world.search,
      queues = world.queues,
      goals = world.goals,
      goalRecords = world.records,
      places = world.places,
      gazetteer = world.gazetteer
    )
    val clients = Scripted(scenario)
    val primary = value(Chain.of(if scenario == Scenario.ResetResume then Vector(first) else Vector(first, second)))
    val other = value(Chain.of(Vector(second)))
    val configured = WorkflowModelReplay.scripted
      .modify(_.reference)
      .setTo(first)
      .modify(_.spending.prices)
      .setTo(value(Price.Spec.prices(Price.Spec("sonnet=0/0; scripted=0/0"))))
      .modify(_.chains)
      .setTo(Map(AgentRole.Extractor -> primary, AgentRole.Planner -> primary, AgentRole.Reviewer -> other))
      .modify(_.saved)
      .setTo(ModelSettings.none)
    val configuration = if scenario == Scenario.AllowanceSpent then
      configured
        .modify(_.spending.logins)
        .setTo(
          PlanPool
            .Logins(claudeCode = PlanPool.Login.ApiKey, codex = PlanPool.Login.ApiKey, opencode = PlanPool.Login.ApiKey)
        )
        .modify(_.spending.allowances)
        .setTo(value(Allowance.Spec.allowances(Allowance.Spec("claude-code:sonnet = 1k tokens/1h"))))
        .modify(_.history)
        .setTo(
          Vector(
            Spending.Step(
              first.wire,
              Spend.At.lift.carried(RunJobs.Stamp.after(RunJobs.Stamp.now(world.clock), Duration.ofSeconds(-60))),
              Usage(
                input = Usage.Tokens(1500L),
                output = Usage.Tokens.none,
                cacheRead = Usage.Tokens.none,
                cacheWrite = Usage.Tokens.none,
                reasoning = Usage.Tokens.none
              ),
              Price.Usd.none
            )
          )
        )
    else configured
    val models = WorkflowModelReplay(world, clients, configuration)
    def reading: PlanReading = PlanReading(
      PlanReading.Window(PlanReading.Limit("claude"), PlanReading.Kind("five_hour"), None),
      PlanReading.Percent.of(BigDecimal(0)),
      Some(Spend.At.lift.carried(RunJobs.Stamp.after(RunJobs.Stamp.now(world.clock), Duration.ofSeconds(3600)))),
      PlanReading.Rejected.Accepted,
      Spend.At.now(world.clock),
      PlanReading.Source.Mod
    )
    val _ = value(models.pools.record(PlanPool.ClaudePlan, Vector(reading)))
    val discovery = Discovery(
      world.sources,
      CurrencyWorkflowContract.planningUpstream,
      world.assessments,
      Discovery.Settings(
        Year(1900L),
        Scholarly.Limit(25),
        Scholarly.Limit(20),
        Scholarly.Limit(100),
        Assessment.Settings(wellCited = Work.Count(50), lowCited = Work.Count(3), Year(2018L))
      )
    )
    val settings = Live.fixed(
      EnrichSource.Settings(
        Body.Length(6000),
        Enrichment.Window.Chars(12000),
        Enrichment.Window.Count(4),
        Enrichment.Minimum(0.9),
        EnrichmentCheck.MaximumYear(3000000L),
        EnrichmentCheck
          .Guards(EnrichmentCheck.Share(1.0), EnrichmentCheck.Gap(500L), Vector(EnrichmentCheck.Text("this date"))),
        ModelStep.Limits(
          ToolLoop.Iteration(4),
          ToolLoop.MaxTokens(1024),
          if scenario == Scenario.ResetResume then ModelStep.Retries(2) else ModelStep.Retries(1),
          ModelStep.Chars(60000),
          retry = ModelStep.Retry(ModelStep.Chars(60000), ModelStep.Points(20))
        ),
        Duration.ofSeconds(30),
        EnrichSource.Network.Disabled
      )
    )
    val canonical = value(
      CanonicalFiles.bundled(AgentDefinition.bundled.flatMap(_.tools).distinct, AgentRole.values.toVector)
    )
    val effective = if scenario == Scenario.PromptRole then
      canonical
        .modify(_.definitions)
        .using(_.map(_.modify(_.role).setTo(AgentRole.Reviewer)))
    else canonical
    def program: EnrichSource = EnrichmentWiring(
      world.sources,
      composition.articles,
      world.gazetteer,
      world.places,
      discovery,
      world.worklist,
      world.queues,
      world.approvals,
      StoredProposals(),
      ApprovalSettlement(StoredProposals(), composition.approvalEffects, ServerAnswers()),
      Live.fixed(DecisionPolicy(automatic = Set.empty, held = Set.empty, authority = Set.empty, autoWait = None)),
      world.transaction,
      authorizer,
      ServerAnswers(),
      settings,
      Live.fixed(Geocode.PlaceholderMin(4)),
      models.selection,
      Canonical.Source.fixed(effective),
      world.clock,
      placements = world.placements
    ).program
    val control = Engine.Control()
    val initial = models.engine(WorkflowModelReplay.pauseAfterNotes(program, control), composition, authorizer)
    val lease = value(world.storage.leases.takeOver(Lease.Name.agents, Lease.Owner("runtime:1"), Lease.Ttl(300L)))
    val queued = value(
      initial.start(
        lease,
        RunService.Request(
          RunJobs.Pipeline("enrich-source"),
          RunJobs.Target.lift.carried(key),
          RunJobs.Document("{}"),
          RunJobs.Dry.No,
          specification = RunJobs.Specification.empty
            .modify(_.budgetUsd)
            .setTo(Some(RunJobs.BudgetUsd.lift.carried(configuration.spending.budgets.run.usd)))
            .modify(_.budgetTokens)
            .setTo(Some(RunJobs.BudgetTokens.lift.carried(configuration.spending.budgets.run.tokens))),
          starter = Some(Principal.Local)
        )
      )
    )
    assertEquals(queued.row.specification.targetKind, Some(RunJobs.TargetKind("source")))
    assertEquals(queued.row.specification.citekey, Some(RunJobs.Citekey.lift.carried(key)))
    val paused = value(initial.execute(lease, queued.row.id, control))
    assertEquals(paused.state, RunState.Paused)
    assertEquals(value(world.sources.get(key)), before)
    if scenario == Scenario.ProviderFailure then
      assertEquals(clients.calls.get(), Vector(first))
      assertEquals(value(world.storage.journal.attempts(queued.row.id)).count(_.kind == StepAttempt.Kind.Model), 1)
      assertEquals(paused.row.observed.resumeAt, None)
    else
      val (holder, restored) = if scenario == Scenario.ResetResume then
        assertEquals(
          paused.row.observed.resumeAt,
          Some(RunJobs.Stamp.after(RunJobs.Stamp.now(world.clock), Duration.ofSeconds(3600)))
        )
        assertEquals(clients.calls.get(), Vector(first))
        world.clock.advance(3600L)
        val _ = value(models.pools.record(PlanPool.ClaudePlan, Vector(reading)))
        val next = value(world.storage.leases.takeOver(Lease.Name.agents, Lease.Owner("runtime:2"), Lease.Ttl(300L)))
        val engine = models.engine(program, composition, authorizer)
        val _ = value(engine.resumeDue(next))
        next -> engine
      else
        val engine = models.engine(program, composition, authorizer)
        val _ = value(engine.control(lease, queued.row.id, Engine.Action.Resume, Engine.Budget.unchanged))
        lease -> engine
      val called = clients.calls.get()
      val done = value(restored.execute(holder, queued.row.id))
      assertEquals(
        done.state,
        RunState.Done,
        done.row.observed.error.map(_.shown).getOrElse("no stored error") +
          "; models: " + clients.calls.get().map(_.wire.shown).mkString(", ")
      )
      if scenario != Scenario.ResetResume then assertEquals(clients.calls.get(), called)
      val expected = if Set(Scenario.PromptRole, Scenario.AllowanceSpent).contains(scenario) then Vector.fill(4)(second)
      else if scenario == Scenario.ResetResume then Vector.fill(5)(first)
      else Vector(first) ++ Vector.fill(4)(second)
      assertEquals(clients.calls.get(), expected)
      val attempts = value(world.storage.journal.attempts(queued.row.id)).filter(_.kind == StepAttempt.Kind.Model)
      assertEquals(attempts.map(_.model), expected.map(model => Some(model.wire)))
      assertEquals(attempts.count(_.checkpoint.state == StepState.Done), 3)
      val source = value(world.sources.get(key))
      assertEquals(source.summary, Some(Source.Summary("Tin reached the Aegean by sea.")))
      assertEquals(source.status, Source.Status.Current)
      assertEquals(source.notes, Some(Source.Notes("accepted [[zqruntime2019_tin]]")))
      assertEquals(value(world.sources.findings(key)).size, 1)
      assertEquals(value(world.approvals.snapshot), Vector.empty)
      if scenario == Scenario.AllowanceSpent then
        assertEquals(
          done.row.observed.warnings.map(_.shown).filter(_.startsWith("extractor: passed over")),
          Vector(
            "extractor: passed over claude-code:sonnet: below its allowance: 1k tokens/1h (1500 used, reserve 0); used local:scripted"
          )
        )

  final private class Scripted(scenario: Scenario) extends ModelClients:
    val calls: SharedState[Vector[ModelRef]] = SharedState(Vector.empty)
    private val successful = AtomicInteger()
    private val replies = Vector(
      """{"summary":5}""",
      """{"summary":"Tin reached the Aegean by sea.","topics":["trade"],"regions":["Anatolia"],"tags":["tin"],"period":null,"status":"current","statusEvidence":"widely cited"}""",
      """{"findings":[{"claim":"The Uluburun ship carried copper and tin.","quote":"The Uluburun ship carried ten tons of copper and one ton of tin.","place":null,"placeKind":null,"start":null,"end":null,"periodName":null,"tags":[],"confidence":"high"}]}""",
      """{"notes":"accepted [[zqruntime2019_tin]]"}"""
    )
    def client(model: ModelRef): Either[Problems, ModelClient] = Right(new ModelClient:
      def ref: ModelRef = model
      def features: Set[ModelClient.Feature] = Set(ModelClient.Feature.Tools)
      def turn(request: ModelTurn.Request): Either[Problems, ModelTurn] =
        val seen = calls.updateAndGet(_ :+ model)
        if model == first && seen.size == 1 then
          if scenario == Scenario.ProviderFailure then
            Left(
              NonEmptyVector.one(
                ModelClients.Problem.Failed(
                  model,
                  ModelClients.Failure
                    .Unreachable(ModelClients.Url("http://provider.test"), ModelClients.Reason("down"))
                )
              )
            )
          else Left(NonEmptyVector.one(ModelClients.Problem.Limited(model, Some(ModelClients.Seconds(3600L)))))
        else
          val reply = replies.lift(successful.getAndIncrement()).getOrElse(fail("an accepted model was called again"))
          Right(
            ModelTurn(
              Some(Message.Text.lift.carried(RunText.reply(reply))),
              Vector.empty,
              ModelTurn.Stop.EndTurn,
              Some(
                Usage(
                  input = Usage.Tokens(1000L),
                  output = Usage.Tokens(100L),
                  cacheRead = Usage.Tokens.none,
                  cacheWrite = Usage.Tokens.none,
                  reasoning = Usage.Tokens.none
                )
              ),
              ModelTurn.ServedBy("runtime-served")
            )
          ))
    def providers: Either[Problems, Vector[ModelClients.Provider]] = Right(Vector.empty)
    def models(provider: ModelRef.Provider): Either[Problems, Vector[ModelRef]] = Right(Vector(first, second))
    def doctor(model: ModelRef, reach: ModelClients.Reach): Either[Problems, ModelClients.Doctor] =
      Right(ModelClients.Doctor(model, Vector.empty, Vector.empty))

  private object RunText extends Newtype[String, Pure]:
    private[RuntimeWorkflowReplay] def reply(text: String): T = carry(text)
