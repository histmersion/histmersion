package com.histmersion
package server

import domain.automation.agents.{
  AgentDefinition,
  AgentRole,
  Checkpoint,
  Engine,
  Lease,
  RunService,
  RunState,
  RunSupervisor,
  StepAttempt,
  StepState,
  ToolName
}
import domain.automation.agents.generation.{Canonical, CanonicalFiles, Definition}
import domain.automation.approvals.{ApprovalSettlement, DecisionPolicy, DecisionState, StoredProposals}
import domain.automation.models.{Message, ModelClient, ModelClients, ModelRef, ModelStep, ModelTurn, ToolLoop, Usage}
import domain.automation.subjects.Approval
import domain.automation.worklists.QueueItem
import domain.catalogue.gazetteer.Geocode
import domain.catalogue.places.Place
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.kernel.time.{Period, Year}
import domain.library.Citekey
import domain.library.acquisition.{
  Assessment,
  Deposited,
  Discovery,
  Followup,
  Retraction,
  Scholarly,
  Wikirefs,
  Work,
  Worklist
}
import domain.library.citations.Edge
import domain.library.findings.Finding
import domain.library.sources.{Body, Patch, Source}
import domain.library.workflows.{AutoEnrich, AutoEnrichment, Enrichment, EnrichmentCheck, EnrichSource}
import kernel.Newtype
import kernel.boundary.text.Show.shown
import operations.grant.{Authorizer, Grant}
import util.database.SharedState
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector
import util.runtime.{Live, Scope, Serial}

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.Assertions

import java.time.Duration

object EnrichWorkflowReplay extends Assertions:
  enum Scenario derives CanEqual:
    case Happy, Dry, Stale, Retracted, Proposal, Automatic, AutomaticOrigin, UnknownPlace, NoText, UpstreamDown,
      AutoIngest, MasterPaused

  private def key = Citekey("zqsource2000_evidence")
  private def reference = Citekey("zqreference2000_evidence")
  private def doi = Work.Doi("10.5555/zq.source")
  private def referenceDoi = Work.Doi("10.5555/zq.reference")
  private def place = Place.Id("zq-harbour")
  private def claim = Finding.Claim("The synthetic ship carried copper and tin.")
  private def body = Body.Text(
    "# Introduction\n\nThe synthetic ship carried ten tons of copper and one ton of tin. Its cargo dates to about 1320 BCE."
  )
  private given Creator = Creator.Manual(Creator.Part.Known(Creator.Surface.Rest))
  private inline given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
  private inline given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
  private def value[A](answer: Either[Problems, A]): A = answer.fold(problems => fail(problems.toString), identity)

  def verify(world: CurrencyWorkflowContract.World, scenario: Scenario): Unit =
    val dry = if scenario == Scenario.Dry then RunJobs.Dry.Yes else RunJobs.Dry.No
    val substantive =
      Set(Scenario.Retracted, Scenario.Proposal, Scenario.Automatic, Scenario.AutomaticOrigin).contains(scenario)
    val initialStatus = if substantive then Source.Status.Current else Source.Status.Unassessed
    val proposedStatus = if substantive then "contested" else "current"
    val put = ApprovalEffectsContract.source
      .modify(_.title)
      .setTo(Source.Title("Synthetic maritime evidence"))
      .modify(_.doi)
      .setTo(Some(Source.Doi.lift.carried(doi)))
      .modify(_.year)
      .setTo(Some(Year(2000L)))
      .modify(_.status)
      .setTo(Some(initialStatus))
      .modify(_.summary)
      .setTo(None)
      .modify(_.notes)
      .setTo(None)
      .modify(_.period)
      .setTo(None)
      .modify(_.topics)
      .setTo(Vector.empty)
      .modify(_.regions)
      .setTo(Vector.empty)
      .modify(_.tags)
      .setTo(Vector.empty)
      .modify(_.findings)
      .setTo(Vector.empty)
      .modify(_.edges)
      .setTo(Vector.empty)
      .modify(_.body)
      .setTo(Option.when(scenario != Scenario.NoText)(body))
    val before = value(world.sources.put(key, put, summon[Creator]))
    val _ = value(
      world.sources.put(
        reference,
        put
          .modify(_.doi)
          .setTo(Some(Source.Doi.lift.carried(referenceDoi)))
          .modify(_.title)
          .setTo(Source.Title("Reference evidence")),
        summon[Creator]
      )
    )
    val _ = value(
      world.places.add(
        Place.Add(
          place,
          Place.Label("Zq Harbour"),
          Place.Kind("site"),
          Place.Point(Place.Lat(36.1), Place.Lon(31.4)),
          Place.Source("manual"),
          Vector(Place.Name.Value("Zq Harbour")),
          None,
          Some(Place.Period(start = Some(Year(-1600L)), end = Some(Year(-1200L))))
        )
      )
    )
    val item = value(
      world.worklist.add(
        Worklist.Added(
          Worklist.Text("Synthetic maritime evidence. https://doi.org/10.5555/zq.source"),
          None,
          Worklist.Status.Open,
          Some(Worklist.Reason("Read the evidence")),
          created = None,
          goal = None,
          job = None,
          summon[Creator]
        )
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
    val model = ScriptedModel(proposedStatus, unknown = scenario == Scenario.UnknownPlace)
    val models = WorkflowModelReplay(world, model)
    val upstream = Upstream(retracted = scenario == Scenario.Retracted, down = scenario == Scenario.UpstreamDown)
    val discovery = Discovery(
      world.sources,
      upstream,
      world.assessments,
      Discovery.Settings(
        Year(1900L),
        searchLimit = Scholarly.Limit(25),
        followupsLimit = Scholarly.Limit(20),
        largest = Scholarly.Limit(100),
        Assessment.Settings(Work.Count(50), Work.Count(3), Year(2018L))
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
          ModelStep.Retries(1),
          ModelStep.Chars(60000),
          retry = ModelStep.Retry(ModelStep.Chars(60000), ModelStep.Points(20))
        ),
        Duration.ofSeconds(30),
        EnrichSource.Network.Enabled
      )
    )
    val automatic = Set(Scenario.Automatic, Scenario.AutomaticOrigin).contains(scenario)
    val policy = Live.fixed(
      DecisionPolicy(
        automatic = if automatic then Set(Approval.Kind("status-change")) else Set.empty,
        held = Set.empty,
        authority = Set.empty,
        autoWait = None
      )
    )
    val baseline = value(
      CanonicalFiles.bundled(AgentDefinition.bundled.flatMap(_.tools).distinct, AgentRole.values.toVector)
    )
    val sourceReads = SharedState(0)
    val prompts = new Canonical.Source:
      def read: Either[Problems, Canonical] =
        val read = sourceReads.updateAndGet(_ + 1)
        Right(
          baseline
            .modify(_.definitions)
            .using(_.map { definition =>
              val changed = definition
                .modify(_.body)
                .setTo(Text.promptBody(definition.body, read))
                .modify(_.maxTurns)
                .setTo(Definition.MaxTurns(2))
              if definition.name == AgentDefinition.EnrichClassify.name then
                changed.modify(_.tools).setTo(Vector(ToolName("facets")))
              else changed
            })
        )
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
      policy,
      world.transaction,
      authorizer,
      ServerAnswers(),
      settings,
      Live.fixed(Geocode.PlaceholderMin(4)),
      models.selection,
      prompts,
      world.clock,
      placements = world.placements
    ).program
    val control = Engine.Control()
    val first = models.engine(WorkflowModelReplay.pauseAfterNotes(program, control), composition, authorizer)
    val firstLease = value(world.storage.leases.takeOver(Lease.Name.agents, Lease.Owner("enrich:1"), Lease.Ttl(300L)))
    val awakened = SharedState(0)
    val hook = AutoEnrichment(
      world.sources,
      world.storage.runs,
      RunEnrichmentDispatch(
        first,
        new RunSupervisor:
          def start()(using Scope): Either[Problems, Unit] = Right(())
          def lease: Option[Lease] = Some(firstLease)
          def awaken(): Unit =
            val _ = awakened.updateAndGet(_ + 1)
          def quiesced[A](work: => Either[Problems, A]): Either[Problems, A] = work
          def close(): Either[Problems, Unit] = Right(())
        ,
        models.selection,
        models.spending
      ),
      Live.fixed(AutoEnrich.Settings(agents = AutoEnrich.Switch.On, autoEnrich = AutoEnrich.Switch.On)),
      ServerAnswers(),
      Serial()
    )
    val queued = if scenario == Scenario.AutoIngest then
      val note = value(hook.stored(key, summon[Creator]))
      val runs = value(world.storage.runs.listed)
      assertEquals(runs.size, 1)
      val created = runs.head
      assert(note.exists(_.shown == s"enrichment queued: run ${created.row.id.shown}"))
      assertEquals(created.row.starter, Some(Principal.Local))
      assertEquals(created.row.creator, summon[Creator])
      assertEquals(created.row.specification.origin, Some(RunJobs.Origin("ingest")))
      assertEquals(created.row.specification.acquireItem, None)
      assertEquals(created.row.specification.budgetTokens, Some(RunJobs.BudgetTokens(400000L)))
      assertEquals(awakened.get(), 1)
      assert(value(hook.stored(key, summon[Creator])).exists(_.shown.contains("is queued")))
      assertEquals(value(world.storage.runs.listed).map(_.row.id), Vector(created.row.id))
      assertEquals(awakened.get(), 1)
      created
    else
      value(
        first.start(
          firstLease,
          RunService.Request(
            RunJobs.Pipeline("enrich-source"),
            RunJobs.Target.lift.carried(key),
            RunJobs.Document("""{"notes":["Use bounded evidence"]}"""),
            dry,
            starter = Some(Principal.Local),
            specification = RunJobs.Specification.empty
              .modify(_.origin)
              .setTo(Some(if scenario == Scenario.AutomaticOrigin then RunJobs.Origin("ingest")
              else RunJobs.Origin("person")))
              .modify(_.acquireItem)
              .setTo(Some(RunJobs.AcquireItem.lift.carried(item.id)))
              .modify(_.budgetUsd)
              .setTo(Some(Decimal.budget))
              .modify(_.budgetTokens)
              .setTo(Some(RunJobs.BudgetTokens(400000L)))
          )
        )
      )
    if scenario == Scenario.MasterPaused then
      masterLoaded(world, firstLease, queued, before)
      val _ = value(first.control(firstLease, queued.row.id, Engine.Action.Resume, Engine.Budget.unchanged))
    val paused = value(first.execute(firstLease, queued.row.id, control))
    if scenario == Scenario.NoText then
      assertEquals(paused.state, RunState.Failed)
      assertEquals(model.requests.get(), Vector.empty)
      assertEquals(sourceReads.get(), 0)
      assertEquals(upstream.calls.get(), Vector.empty)
      assertEquals(value(world.sources.get(key)), before)
      assertEquals(value(world.worklist.find(item.id)), item)
      assertEquals(value(world.queues.listed(QueueItem.List.Log)), Vector.empty)
    else
      assertEquals(paused.state, RunState.Paused)
      assertEquals(model.requests.get().size, 5)
      assertEquals(sourceReads.get(), 3)
      assertEquals(model.requests.get().map(_.maxIterations).distinct, Vector(ToolLoop.Iteration(2)))
      assertEquals(
        model.requests
          .get()
          .map(request => Vector(1, 2, 3).filter(index => request.system.shown.contains(s"Live prompt read $index"))),
        Vector(Vector(1), Vector(1), Vector(2), Vector(2), Vector(3))
      )
      assertEquals(value(world.sources.get(key)), before)
      assertEquals(value(world.sources.findings(key)), Vector.empty)
      assertEquals(value(world.queues.listed(QueueItem.List.Log)), Vector.empty)
      val looked = model.lookups.get()
      if scenario == Scenario.Stale then
        world.clock.advance(1L)
        val input = Finding.Input(
          claim,
          region = None,
          point = None,
          period = None,
          periodName = None,
          Vector.empty,
          confidence = Some(Finding.Confidence.High),
          significance = None
        )
        val _ = value(
          world.sources.patch(
            key,
            Patch.empty
              .modify(_.summary)
              .setTo(Some(Source.Summary("Independent retained summary")))
              .modify(_.findings)
              .setTo(Some(Patch.Findings(Vector(input), Vector.empty, None))),
            summon[Creator]
          )
        )
      val secondLease = value(
        world.storage.leases.takeOver(Lease.Name.agents, Lease.Owner("enrich:2"), Lease.Ttl(300L))
      )
      val resumed = models.engine(program, composition, authorizer)
      val _ = value(resumed.control(secondLease, queued.row.id, Engine.Action.Resume, Engine.Budget.unchanged))
      val finished = value(resumed.execute(secondLease, queued.row.id))
      assertEquals(finished.state, RunState.Done)
      assertEquals(model.requests.get().size, 5)
      assertEquals(model.lookups.get(), looked)
      assertEquals(sourceReads.get(), 3)
      assertEquals(upstream.calls.get().count(_ == "references"), 1)
      assertEquals(upstream.calls.get().count(_ == "work"), if scenario == Scenario.MasterPaused then 1 else 2)
      if scenario == Scenario.MasterPaused then
        val names = value(world.storage.journal.attempts(queued.row.id)).map(_.checkpoint.name.shown)
        assertEquals(names.count(_ == "load"), 1)
        assertEquals(names.count(_ == "metadata"), 1)
      assertEquals(upstream.calls.get().count(_ == "updates"), 1)
      val rows = value(world.sources.findings(key))
      val source = value(world.sources.get(key))
      if dry == RunJobs.Dry.Yes then
        assertEquals(source, before)
        assertEquals(rows, Vector.empty)
        assertEquals(value(world.sources.edges(key)).outgoing, Vector.empty)
        assertEquals(value(world.worklist.find(item.id)), item)
        assertEquals(value(world.assessments.recorded(key)), None)
        assertEquals(value(world.queues.listed(QueueItem.List.Log)), Vector.empty)
        assertEquals(value(world.approvals.snapshot), Vector.empty)
      else
        assertEquals(rows.map(_.claim), Vector(claim))
        if scenario != Scenario.Stale then
          assert(rows.forall(_.creator == EnrichSource.creator))
          assertEquals(rows.flatMap(_.point).size, if scenario == Scenario.UnknownPlace then 0 else 1)
          assertEquals(source.summary, Some(Source.Summary("Synthetic evidence places tin on a ship.")))
        else assertEquals(source.summary, Some(Source.Summary("Independent retained summary")))
        assertEquals(source.notes, Some(Source.Notes("The bounded claim is supported by [[zqsource2000_evidence]].")))
        assertEquals(source.tags, Vector(Source.Tag("tin_trade")))
        assertEquals(source.period, Some(value(Period.from(start = Year(-1600L), end = Year(-1200L)))))
        assertEquals(
          source.status,
          if scenario == Scenario.Retracted then Source.Status.Retracted
          else if scenario == Scenario.Automatic then Source.Status.Contested
          else Source.Status.Current
        )
        val closed = value(world.worklist.find(item.id))
        if scenario == Scenario.AutoIngest then
          assertEquals(closed, item)
          assert(value(hook.stored(key, summon[Creator])).exists(_.shown.contains("already has 1 finding")))
          assertEquals(value(world.storage.runs.listed).map(_.row.id), Vector(queued.row.id))
          assertEquals(awakened.get(), 1)
        else
          assertEquals(closed.status, Worklist.Status.Done)
          assertEquals(closed.closedBy.map(_.shown), Some(queued.row.id.shown))
          assert(closed.reason.exists(_.shown == "Read the evidence · ingested as [[zqsource2000_evidence]]"))
        val logs = value(world.queues.listed(QueueItem.List.Log))
        assertEquals(logs.size, 1)
        assert(logs.forall(_.mark.creator == EnrichSource.creator))
        val decisions = value(world.approvals.snapshot)
        if Set(Scenario.Proposal, Scenario.Automatic, Scenario.AutomaticOrigin).contains(scenario) then
          assertEquals(decisions.size, 1)
          assertEquals(
            decisions.map(_.state),
            Vector(if scenario == Scenario.Automatic then DecisionState.Approved else DecisionState.Open)
          )
          assert(decisions.forall(_.creator == EnrichSource.creator))
        else assertEquals(decisions, Vector.empty)
        if scenario == Scenario.UpstreamDown then
          assertEquals(value(world.sources.edges(key)).outgoing, Vector.empty)
          assert(finished.row.observed.warnings.exists(_.shown.startsWith("metadata:")))
          assert(finished.row.observed.warnings.exists(_.shown.startsWith("refs:")))
        else
          assertEquals(
            value(world.sources.edges(key)).outgoing,
            Vector(Edge.Outgoing(Edge.Name.of(reference), Edge.Kind.References))
          )
          assert(value(world.assessments.recorded(key)).nonEmpty)
        if scenario == Scenario.UnknownPlace then
          assert(finished.row.observed.warnings.exists(_.shown.contains("gazetteer")))
          assert(finished.row.observed.warnings.exists(_.shown.contains("without a point")))
      val attempts = value(world.storage.journal.attempts(queued.row.id))
      val successful = attempts.filter(_.checkpoint.state == StepState.Done)
      assertEquals(
        successful.map(_.checkpoint.name.shown).distinct,
        Vector(
          "load",
          "metadata",
          "classify",
          "findings-1",
          "geocode",
          "notes",
          "patch",
          "refs",
          "assess",
          "status",
          "close"
        )
      )
      assertEquals(successful.count(_.checkpoint.name.shown == "patch"), 1)
      assertEquals(successful.count(_.checkpoint.name.shown == "close"), 1)
      val modeled = attempts.filter(_.kind == StepAttempt.Kind.Model)
      assertEquals(modeled.size, 4)
      assertEquals(modeled.count(_.checkpoint.state == StepState.Failed), 1)
      assert(modeled.forall(_.model.contains(ModelRef.Wire("local:scripted"))))
      val classifier = modeled.find(_.checkpoint.name.shown == "classify").getOrElse(fail("classifier"))
      assertEquals(classifier.usage.input, Usage.Tokens(2000L))
      assertEquals(classifier.turns.map(_.shown), Some("2"))
      val written = successful.filter(_.wouldWrite.nonEmpty).map(_.checkpoint.name.shown)
      if dry == RunJobs.Dry.Yes then assert(written.contains("patch") && written.contains("close"))
      val prompts = model.requests.get().flatMap(_.messages.collect { case Message.User(text) => text.shown })
      if scenario != Scenario.AutoIngest then
        assert(prompts.exists(text => text.contains("Extract the findings") && text.contains("Use bounded evidence")))
      assert(!prompts.exists(text => text.startsWith("Classify") && text.contains("Use bounded evidence")))
      assert(!prompts.exists(text => text.startsWith("Write the notes") && text.contains("Use bounded evidence")))

  private def masterLoaded(
      world: CurrencyWorkflowContract.World,
      lease: Lease,
      run: RunService.Record,
      source: Source
  ): Unit =
    val text =
      "# Introduction\\n\\nThe synthetic ship carried ten tons of copper and one ton of tin. Its cargo dates to about 1320 BCE."
    val loaded = Text.output(
      s"""{"authors":[],"citekey":"${key.shown}","doi":"${doi.shown}","existingClaims":[],"hasNotes":false,"hasPeriod":false,"hasSummary":false,"head":"$text","period":null,"regions":[],"status":"unassessed","tags":[],"title":"Synthetic maritime evidence","topics":[],"updatedAt":"${source.updated.shown}","venue":null,"windows":[{"heading":"Introduction","index":1,"text":"$text"}],"year":2000}"""
    )
    val metadata = Checkpoint.Output("""{"checked":true,"differences":[],"note":""}""")
    value(
      CurrencyWorkflowContract.pausedByMaster(
        world,
        lease,
        run,
        Vector(
          Checkpoint(Checkpoint.Seq.first, Checkpoint.Name("load"), StepState.Done, loaded),
          Checkpoint(Checkpoint.Seq.after(Checkpoint.Seq.first), Checkpoint.Name("metadata"), StepState.Done, metadata)
        ).map(CurrencyWorkflowContract.Recorded(_, StepAttempt.Kind.Code, None))
      )
    )

  final private class ScriptedModel(status: String, unknown: Boolean) extends ModelClients:
    val requests: SharedState[Vector[ModelTurn.Request]] = SharedState(Vector.empty)
    val lookups: SharedState[Int] = SharedState(0)
    def client(model: ModelRef): Either[Problems, ModelClient] =
      val _ = lookups.updateAndGet(_ + 1)
      Right(new ModelClient:
        def ref: ModelRef = model
        def features: Set[ModelClient.Feature] = Set(ModelClient.Feature.Tools)
        def turn(request: ModelTurn.Request): Either[Problems, ModelTurn] =
          val seen = requests.updateAndGet(_ :+ request)
          val schema = request.answer.schema.shown
          val usage = Some(
            Usage(
              input = Usage.Tokens(1000L),
              output = Usage.Tokens(100L),
              cacheRead = Usage.Tokens.none,
              cacheWrite = Usage.Tokens.none,
              reasoning = Usage.Tokens.none
            )
          )
          if schema.contains("\"statusEvidence\"") then
            val consulted = request.messages.exists {
              case Message.ToolResult(_, tool, _)            => tool == ToolName("facets")
              case Message.User(_) | Message.Assistant(_, _) => false
            }
            if !consulted then
              assertEquals(request.tools.map(_.name).toSet, Set(ToolName("facets")))
              Right(
                ModelTurn(
                  None,
                  Vector(
                    Message
                      .Call(Message.Call.Id("facets-1"), ToolName("facets"), Message.Call.Input("{\"field\":\"tags\"}"))
                  ),
                  ModelTurn.Stop.ToolUse,
                  usage,
                  ModelTurn.ServedBy("scripted")
                )
              )
            else
              Right(
                ModelTurn(
                  Some(
                    Text.message(
                      s"""{"summary":"Synthetic evidence places tin on a ship.","topics":["trade"],"regions":["Anatolia"],"tags":["Tin Trade"],"period":{"start":{"value":1600,"unit":"BCE"},"end":{"value":1200,"unit":"BCE"},"name":null},"status":"$status","statusEvidence":"The source supplies the evidence"}"""
                    )
                  ),
                  Vector.empty,
                  ModelTurn.Stop.EndTurn,
                  usage,
                  ModelTurn.ServedBy("scripted")
                )
              )
          else if schema.contains("\"findings\"") then
            assertEquals(request.tools, Vector.empty)
            val first = seen.count(_.answer.schema == request.answer.schema) == 1
            val place = if unknown then "Unknown harbour" else "Zq Harbour"
            val good =
              s"""{"claim":"The synthetic ship carried copper and tin.","quote":"The synthetic ship carried ten tons of copper and one ton of tin.","place":"$place","placeKind":"site","start":{"value":1320,"unit":"BCE"},"end":null,"periodName":null,"tags":["shipwreck"],"confidence":"high"}"""
            val bad =
              """{"claim":"An unsupported transport claim.","quote":"An invented sentence absent from this source window.","place":null,"placeKind":null,"start":null,"end":null,"periodName":null,"tags":[],"confidence":"medium"}"""
            Right(
              ModelTurn(
                Some(Text.message(s"""{"findings":[$good${if first then s",$bad" else ""}]}""")),
                Vector.empty,
                ModelTurn.Stop.EndTurn,
                usage,
                ModelTurn.ServedBy("scripted")
              )
            )
          else
            assertEquals(request.tools, Vector.empty)
            Right(
              ModelTurn(
                Some(Text.message("""{"notes":"The bounded claim is supported by [[zqsource2000_evidence]]."}""")),
                Vector.empty,
                ModelTurn.Stop.EndTurn,
                usage,
                ModelTurn.ServedBy("scripted")
              )
            ))
    def providers: Either[Problems, Vector[ModelClients.Provider]] = Right(Vector.empty)
    def models(provider: ModelRef.Provider): Either[Problems, Vector[ModelRef]] = Right(Vector.empty)
    def doctor(model: ModelRef, reach: ModelClients.Reach): Either[Problems, ModelClients.Doctor] = Right(
      ModelClients.Doctor(model, Vector.empty, Vector.empty)
    )

  final private class Upstream(retracted: Boolean, down: Boolean) extends Scholarly:
    val calls: SharedState[Vector[String]] = SharedState(Vector.empty)
    private def called(name: String): Unit =
      val _ = calls.updateAndGet(_ :+ name)
    private def unavailable[A]: Either[Problems, A] = Left(NonEmptyVector.one(Worklist.Problem.Unavailable))
    def work(asked: Work.Doi): Either[Problems, Work] =
      called("work")
      if down then unavailable
      else
        Right(
          Work
            .empty(asked)
            .modify(_.title)
            .setTo(Some(Work.Title("Synthetic maritime evidence")))
            .modify(_.year)
            .setTo(Some(Year(2000L)))
            .modify(_.citedBy)
            .setTo(Some(Work.Count(100)))
            .modify(_.standing)
            .setTo(if retracted then Work.Standing.Retracted else Work.Standing.Standing)
        )
    def references(asked: Work.Doi): Either[Problems, Deposited.Listed] =
      called("references")
      if down then unavailable
      else
        val reference =
          Deposited(Some(Work.Title("Reference evidence")), Vector.empty, Some(Year(2000L)), Some(referenceDoi), None)
        Right(Deposited.Listed(Deposited.Backend.Crossref, Vector(reference, reference)))
    def updates(asked: Work.Doi): Either[Problems, Vector[Assessment.Update]] =
      called("updates")
      if down then unavailable else Right(Vector.empty)
    def citing(work: Work, since: Option[Year], limit: Scholarly.Limit): Either[Problems, Followup.Listed] =
      throw AssertionError("unexpected citing")
    def search(asked: Scholarly.Search): Either[Problems, Vector[Work]] = throw AssertionError("unexpected search")
    def article(page: Wikirefs.Page): Either[Problems, Wikirefs.Article] = throw AssertionError("unexpected article")
    def retractions(): Either[Problems, Retraction.Csv] = throw AssertionError("unexpected mirror")

  private object Text extends Newtype[String, Pure]:
    def output(document: String): Checkpoint.Output = Checkpoint.Output.lift.carried(carry(document))
    private[EnrichWorkflowReplay] def promptBody(body: Definition.Body, read: Int): Definition.Body =
      Definition.Body.lift.carried(carry(s"${unwrap(lift.carried(body))}\n\nLive prompt read $read\n"))
    def message(value: String): Message.Text = Message.Text.lift.carried(carry(value))

  private object Decimal extends Newtype[BigDecimal, Pure]:
    def budget: RunJobs.BudgetUsd = RunJobs.BudgetUsd.lift.carried(carry(BigDecimal(10)))
