package com.histmersion
package server

import api.automation.agents.RunInfo as WireRunInfo
import config.automation.{
  AgentStateConfig,
  RunDocumentConfig,
  RunReadConfig,
  RunSupervisorConfig,
  RunTokenConfig,
  RunWatchdogConfig,
  StepConfig
}
import config.settings.Layers
import domain.automation.agents.{
  AgentDefinition,
  Checkpoint,
  Engine,
  JsonCheckpoint,
  Lease,
  RunControllers,
  RunDocuments,
  RunModels,
  RunSelection,
  RunService,
  RunState,
  RunSteps,
  RunSupervisor,
  RunToken,
  RunTokens,
  StepState,
  StepTokens,
  ToolName
}
import domain.automation.models.{
  Answer,
  Budgets,
  JsonAnswer,
  Message,
  ModelClients,
  ModelRef,
  ModelStep,
  ReservingClients,
  ToolLoop,
  Usage
}
import domain.automation.workflows.Contributions
import domain.kernel.creator.Creator
import domain.kernel.entity.{Id, IdSource}
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import kernel.Secret
import operations.grant.{Authorizer, Grant}
import operations.registry.Answers
import util.database.SharedMemory
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector
import util.runtime.{Live, Scope}
import util.settings.Setting

import java.security.SecureRandom
import java.time.Clock

import scala.caps.CapSet

object ScriptedRunCheck:
  def verdict(
      bundled: Bundled,
      clock: Clock,
      answers: Answers,
      wording: RunErrors.Wording
  ): Either[Problems, ServerExit] =
    RunCheckClients.open(bundled, clock)((clients, spending) =>
      replayed(bundled.reference, clock, clients, spending, answers, wording)
    )

  private[server] def replayed(
      reference: String,
      clock: Clock,
      clients: ModelClients,
      spending: ReservingClients.Settings,
      answers: Answers,
      wording: RunErrors.Wording
  ): Either[Problems, ServerExit] =
    given Creator = Creator.unrecorded
    val configured = for
      layers <- Layers.of(reference, Layers.UserFile.none, Map.empty).left.map(NonEmptyVector.one(_))
      documents <- RunDocumentConfig
        .settings(layers.resolved)
        .left
        .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.agents.run-documents"))))
      policy <- RunSupervisorConfig
        .settings(layers.resolved)
        .left
        .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.agents"))))
      watchdog <- RunWatchdogConfig
        .settings(layers.resolved)
        .left
        .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.agents.watchdog"))))
      limits <- StepConfig
        .limits(layers.resolved)
        .left
        .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.agents.step"))))
      tokenGrace <- RunTokenConfig
        .settings(layers.resolved)
        .left
        .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.agents.run-tokens"))))
      scratch <- AgentStateConfig
        .settings(layers.resolved)
        .left
        .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.agents.state"))))
      reading <- RunReadConfig
        .settings(layers.resolved)
        .left
        .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.agents.run-facet-values"))))
    yield (documents, policy, watchdog, limits, tokenGrace, scratch, reading)
    configured.flatMap { (documents, policy, watchdog, limits, tokenGrace, scratch, reading) =>
      val frozen = Clock.fixed(clock.instant(), clock.getZone)
      val ids = IdSource.counting(frozen.instant())
      val memory = SharedMemory()
      val storage = RunStorage.inMemory(memory, frozen, ids, RunDocuments(Live.fixed(documents)))
      val calls = memory.cell(0)
      val phase = memory.cell(0)
      val writes = memory.cell(0)
      val codec = JsonCheckpoint.of[WireRunInfo.Resume]
      val question = ToolLoop.Step(
        ToolLoop.System("Answer with an empty JSON object."),
        Message.Text("Check the scripted runtime."),
        Vector.empty,
        JsonAnswer.of[WireRunInfo.Resume](Answer.Shape(Answer.Schema("{\"type\":\"object\"}"), None)),
        limits.maxIterations,
        limits.maxTokens
      )
      val tokens = RunTokens(frozen, SecureRandom(), memory.cell(Vector.empty))
      val authorizer = Authorizer(new Authorizer.Policy:
        def permits(principal: Principal): Set[Grant.Name] = Set(Grant.LibraryRead.name))
      val contributed =
        Contributions[CapSet^{}](Vector.empty, Vector.empty, Vector.empty, Vector.empty, Vector.empty, Vector.empty)
      val whole = new RunModels.Whole:
        def request(
            definition: AgentDefinition.Name,
            known: Vector[ToolName],
            offered: Vector[ToolName],
            token: Secret[RunToken.Text]
        ): ModelStep = ModelStep(None, known, Vector.empty, None, None)
      val workflows = new Engine.Workflows:
        def pipelines: Set[RunJobs.Pipeline] = Set(RunJobs.Pipeline("self-check"))
        override def version(pipeline: RunJobs.Pipeline): Option[RunJobs.Version] = Some(RunJobs.Version(1))
        def run(record: RunService.Record, steps: RunSteps): Either[RunSteps.Halt, Unit] =
          val models = RunModels(
            record,
            steps,
            Principal.Local,
            contributed,
            authorizer,
            StepTokens(tokens, authorizer, tokenGrace),
            clients,
            spending,
            whole,
            limits = Live.fixed(limits),
            selection = RunSelection.single
          )
          models
            .model(
              AgentDefinition.EnrichFindings,
              Checkpoint.Name("scripted-model"),
              ModelRef(ModelRef.Provider("claude-code"), ModelRef.Model("sonnet")),
              question,
              codec,
              StepState.MaxRetries.lift.carried(limits.retries),
              watchdog.stall,
              Vector.empty
            ) { answer =>
              val _ = calls.updateAndGet(_ + 1)
              Right(answer)
            }
            .flatMap { answer =>
              if phase.get() == 0 then
                phase.set(1)
                Left(RunSteps.Halt.Pause(NonEmptyVector.one(Engine.Refused.Requested)))
              else
                steps
                  .code(Checkpoint.Name("dry-write"), codec) { writing =>
                    writing.write(Checkpoint.Output("{\"selfCheck\":true}")) {
                      val _ = writes.updateAndGet(_ + 1)
                      Right(answer)
                    }(answer)
                  }
                  .map(_ => ())
            }
      val engine = Engine(
        storage.runs,
        storage.journal,
        storage.leases,
        workflows,
        frozen,
        memory,
        RunErrors(answers, ids, wording),
        Live.fixed(watchdog),
        Live.fixed(policy.retention)
      )
      for
        caps <- spending.spending
        lease <- storage.leases.takeOver(Lease.Name.agents, Lease.Owner("self-check"), policy.ttl)
        _ <- engine.reconcile(lease)
        controller = RunControllers(
          storage.runs,
          storage.journal,
          engine,
          CheckSupervisor(lease),
          new RunControllers.Defaults:
            def defaults(pipeline: RunJobs.Pipeline): Either[Problems, Budgets.PerRun] =
              Right(caps.budgets.run)
          ,
          Live.fixed(scratch),
          Live.fixed(reading),
          frozen
        )
        queued <- controller.start(
          WireRunInfo.Start(
            WireRunInfo.Pipeline("self-check"),
            WireRunInfo.Target("fixture"),
            params = None,
            dryRun = Some(WireRunInfo.Dry(literal = true)),
            model = None,
            budgetUsd = None,
            budgetTokens = None,
            acquireItem = None,
            goal = None,
            parent = None,
            createdBy = None,
            via = None,
            fix = None,
            rounds = None,
            title = None,
            kind = None,
            query = None,
            topics = None,
            tags = None,
            modelFor = None
          ),
          Principal.Local
        )
        id = Id.lift[RunJobs.Row].carried(queued.id)
        paused <- engine.execute(lease, id)
        _ <- controller.control(
          queued.id,
          Engine.Action.Resume,
          WireRunInfo.Resume(budgetUsd = None, budgetTokens = None)
        )
        done <- engine.execute(lease, id)
        attempts <- storage.journal.attempts(id)
      yield
        if paused.state == RunState.Paused && done.state == RunState.Done && done.row.dry == RunJobs.Dry.Yes &&
          calls.get() == 1 && writes.get() == 0 && attempts.size == 2 &&
          attempts.forall(_.checkpoint.state == StepState.Done) && attempts.lastOption.exists(_.wouldWrite.isDefined) &&
          attempts.headOption.exists(attempt =>
            attempt.actualModel.contains(ModelRef.Wire("scripted-cli")) && attempt.usage.input == Usage.Tokens(10L)
          )
        then ServerExit.Stopped
        else ServerExit.Failed
    }

  final private class CheckSupervisor(held: Lease) extends RunSupervisor:
    def lease: Option[Lease] = Some(held)
    def start()(using Scope): Either[Problems, Unit] = Right(())
    def awaken(): Unit = ()
    def quiesced[A](work: => Either[Problems, A]): Either[Problems, A] = work
    def close(): Either[Problems, Unit] = Right(())
