package com.histmersion
package server

import domain.automation.agents.{AgentDefinition, AgentRole, Lease, RunService, RunState, ToolName}
import domain.automation.agents.generation.{Canonical, CanonicalFiles}
import domain.automation.approvals.{ApprovalSettlement, DecisionPolicy, StoredProposals}
import domain.automation.models.{Message, ModelClient, ModelClients, ModelRef, ModelStep, ModelTurn, ToolLoop, Usage}
import domain.catalogue.gazetteer.Geocode
import domain.catalogue.places.Place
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
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.text.Show.shown
import operations.grant.{Authorizer, Grant}
import util.database.SharedState
import util.jobs.RunJobs
import util.runtime.Live

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import hearth.kindlings.jsoniterjson.{Json, JsonObject}
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.Assertions

import java.time.Duration
import java.util.concurrent.atomic.AtomicInteger

final class OriginalEnrichmentReplay(world: CurrencyWorkflowContract.World) extends Assertions:
  import OriginalEnrichmentReplay.*

  private given Creator = Creator.Manual(Creator.Part.Known(Creator.Surface.Internal))
  private inline given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
  private inline given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
  private inline given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
  private def value[A](result: Either[Problems, A]): A = result.fold(problems => fail(problems.toString), identity)

  def verify(): Unit =
    val _ = value(
      world.places.add(
        Place.Add(
          Place.Id("zzagent_place"),
          Place.Label("Zzagentville"),
          Place.Kind("site"),
          Place.Point(Place.Lat(36.1), Place.Lon(31.4)),
          Place.Source("manual"),
          Vector(Place.Name.Value("Zzagentville")),
          None,
          Some(Place.Period(start = Some(Year(-1600L)), end = Some(Year(-1200L))))
        )
      )
    )
    val _ = value(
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
                "# Introduction\n\nTin was essential for bronze. The Uluburun ship carried ten tons of copper and one ton of tin.\nIts cargo dates to about 1320 BCE.\n"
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
    val capture = AutomationCapture.open("")
    val events = capture.events.filter(event =>
      DataOracle.text(event, "suite") == "AgentEngineSuite" && DataOracle.text(event, "test") == heading
    )
    val scripts = events
      .filter(event => DataOracle.text(event, "kind") == "model-script")
      .flatMap(event => capture.expand(DataOracle.field(event, "input")).asArray.getOrElse(fail("model scripts")))
    val clients = Scripted(scripts)
    val models = WorkflowModelReplay(world, clients)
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
          ToolLoop.Iteration(6),
          ToolLoop.MaxTokens(4096),
          ModelStep.Retries(2),
          ModelStep.Chars(60000),
          retry = ModelStep.Retry(ModelStep.Chars(60000), ModelStep.Points(20))
        ),
        Duration.ofSeconds(30),
        EnrichSource.Network.Enabled
      )
    )
    val canonical = value(
      CanonicalFiles.bundled(AgentDefinition.bundled.flatMap(_.tools).distinct, AgentRole.values.toVector)
    )
    val program = EnrichmentWiring(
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
      Canonical.Source.fixed(canonical),
      world.clock,
      placements = world.placements
    ).program
    val engine = models.engine(program, composition, authorizer)
    val lease = value(world.storage.leases.takeOver(Lease.Name.agents, Lease.Owner("original:1"), Lease.Ttl(300L)))
    val queued = value(
      engine.start(
        lease,
        RunService.Request(
          RunJobs.Pipeline("enrich-source"),
          RunJobs.Target.lift.carried(key),
          RunJobs.Document("{}"),
          RunJobs.Dry.No,
          starter = Some(Principal.Local),
          specification = RunJobs.Specification.empty
            .modify(_.budgetUsd)
            .setTo(Some(Amount.budget))
            .modify(_.budgetTokens)
            .setTo(Some(RunJobs.BudgetTokens(400000L)))
            .modify(_.origin)
            .setTo(Some(RunJobs.Origin("person")))
        )
      )
    )
    val done = value(engine.execute(lease, queued.row.id))
    assertEquals(done.state, RunState.Done, done.row.observed.error.map(_.shown).getOrElse("no stored error"))
    assertEquals(clients.requests.get().size, 5)
    val source = value(world.sources.get(key))
    assertEquals(source.summary, Some(Source.Summary("Tin reached the Aegean by sea.")))
    assertEquals(source.status, Source.Status.Current)
    assertEquals(source.notes.map(_.shown.trim), Some("The source traces tin by sea [[zzagent2019_tin]]."))
    assertEquals(source.tags.map(_.shown), Vector("tin_trade"))
    val findings = value(world.sources.findings(key))
    assertEquals(findings.size, 1)
    assertEquals(findings.map(_.claim.shown), Vector("The Uluburun ship carried copper and tin."))
    assertEquals(value(world.places.get(Place.Id("zzagent_place"), None)).findings, Place.Hit.Findings(1))
    val attempts = value(world.storage.journal.attempts(queued.row.id))
    val block = AutomationLedger
      .blocks(DataOracle.resource("m9/frozen/automation/runs/AgentEngineSuite.txt"))
      .find(_._1 == heading)
      .getOrElse(fail("original engine block"))
      ._2
    val expected = block.linesIterator
      .filter(line => line.startsWith("agent_steps ") || line.startsWith("agent_messages "))
      .mkString("", "\n", "\n")
    val requests = clients.requests.get().filter(_.iteration == ToolLoop.Iteration(1))
    val recorded = events
      .filter(event => DataOracle.text(event, "kind") == "model-request")
      .map(event => capture.expand(DataOracle.field(event, "input")))
    assertEquals(requests.size, recorded.size)
    requests.zip(recorded).foreach { (actual, original) =>
      assertEquals(DataOracle.digest(actual.system.shown), DataOracle.digest(DataOracle.text(original, "system")))
      val user = actual.messages.collect { case Message.User(text) => text.shown }.mkString("\n")
      assertEquals(user, DataOracle.text(original, "user"))
      assertEquals(
        writeToString(sorted(DataOracle.json(actual.answer.schema.shown))),
        writeToString(sorted(DataOracle.field(original, "schema")))
      )
      assertEquals(DataOracle.json(writeToString(actual.maxTokens)), DataOracle.field(original, "maxTokens"))
      assertEquals(DataOracle.json(writeToString(actual.maxIterations)), DataOracle.field(original, "maxIterations"))
      val offered = Json.fromValues(
        actual.tools.map(tool =>
          Json.obj(
            "name" -> Json.fromString(tool.name.shown),
            "description" -> Json.fromString(tool.description.shown),
            "schema" -> DataOracle.json(tool.input.shown)
          )
        )
      )
      assertEquals(writeToString(sorted(offered)), writeToString(sorted(DataOracle.field(original, "tools"))))
    }
    assertEquals(AutomationTranscript.rendered(AutomationTranscript.models(attempts)), expected)

object OriginalEnrichmentReplay:
  private def key = Citekey("zzagent2019_tin")
  private def heading =
    "enrich-source: verified answers become one patch; quotes checked, places geocoded, steps checkpointed"
  private def ref = ModelRef(ModelRef.Provider("local"), ModelRef.Model("scripted"))

  private object Amount extends Newtype[BigDecimal, Pure]:
    def budget: RunJobs.BudgetUsd = RunJobs.BudgetUsd.lift.carried(carry(BigDecimal(2)))

  private object Text extends Newtype[String, Pure]:
    def of(value: String): T = carry(value)

  private object Count extends Newtype[Long, Pure]:
    def tokens(value: Json, name: String): Usage.Tokens = Usage.Tokens.lift.carried(
      carry(
        DataOracle
          .field(value, name)
          .asNumber
          .flatMap(_.toLong)
          .getOrElse(throw IllegalArgumentException("recorded tokens"))
      )
    )

  private def sorted(value: Json): Json = value.asObject match
    case Some(fields) =>
      Json.fromJsonObject(JsonObject.fromIterable(fields.fields.sortBy(_._1).map((key, entry) => key -> sorted(entry))))
    case None => value.asArray.fold(value)(values => Json.fromValues(values.map(sorted)))

  final private class Scripted(scripts: Vector[Json]) extends ModelClients, Assertions:
    val requests: SharedState[Vector[ModelTurn.Request]] = SharedState(Vector.empty)
    private val next = AtomicInteger()
    def client(model: ModelRef): Either[Problems, ModelClient] =
      assertEquals(model, ref)
      Right(new ModelClient:
        def ref: ModelRef = model
        def features: Set[ModelClient.Feature] = Set(ModelClient.Feature.Tools)
        def turn(request: ModelTurn.Request): Either[Problems, ModelTurn] =
          val _ = requests.updateAndGet(_ :+ request)
          val response = scripts.lift(next.getAndIncrement()).getOrElse(fail("an unrecorded model turn"))
          val usage = DataOracle.field(response, "usage")
          val stop = DataOracle.text(response, "stopReason") match
            case "EndTurn" => ModelTurn.Stop.EndTurn
            case "ToolUse" => ModelTurn.Stop.ToolUse
            case other     => fail("unhandled original stop reason: " + other)
          Right(
            ModelTurn(
              Some(Message.Text.lift.carried(Text.of(DataOracle.text(response, "textContent")))),
              DataOracle
                .array(response, "toolCalls")
                .map(call =>
                  Message.Call(
                    Message.Call.Id.lift.carried(Text.of(DataOracle.text(call, "id"))),
                    ToolName.lift.carried(Text.of(DataOracle.text(call, "toolName"))),
                    Message.Call.Input.lift.carried(Text.of(DataOracle.text(call, "input")))
                  )
                ),
              stop,
              Some(
                Usage(
                  input = Count.tokens(usage, "inputTokens"),
                  output = Count.tokens(usage, "outputTokens"),
                  cacheRead = Count.tokens(usage, "cachedInputTokens"),
                  cacheWrite = Count.tokens(usage, "cacheWriteInputTokens"),
                  reasoning = Count.tokens(usage, "reasoningTokens")
                )
              ),
              ModelTurn.ServedBy.lift.carried(Text.of(DataOracle.text(response, "model")))
            )
          ))
    def providers: Either[Problems, Vector[ModelClients.Provider]] = Right(Vector.empty)
    def models(provider: ModelRef.Provider): Either[Problems, Vector[ModelRef]] = Right(Vector(ref))
    def doctor(model: ModelRef, reach: ModelClients.Reach): Either[Problems, ModelClients.Doctor] =
      Right(ModelClients.Doctor(model, Vector.empty, Vector.empty))
