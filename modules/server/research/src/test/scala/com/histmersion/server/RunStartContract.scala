package com.histmersion
package server

import domain.automation.agents.{
  AgentRole,
  Engine,
  Lease,
  RunAdmission,
  RunOptions,
  RunOptionsParser,
  RunService,
  RunSteps
}
import domain.automation.goals.GoalRecordService
import domain.automation.subjects.Goal
import domain.automation.workflows.WorkflowDefinition
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.{Problem, Problems}
import domain.library.Citekey
import domain.library.sources.Source
import domain.library.workflows.{CurrencyCheck, EnrichSource}
import domain.research.articles.{Article, Slug, WritingService}
import domain.research.workflows.{CompileArticle, ReviewArticle}
import util.database.SharedMemory
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import scala.caps.SharedCapability

trait RunStartContract extends FunSuite:
  import RunStartContract.*

  protected def withWorld[A](use: ResearchWorkflowContract.World => A): A

  test("a start follows a renamed source to its current citekey and refuses a source that is not there"):
    withWorld { world =>
      CompileWorkflowContract.seed(world)
      val _ = value(
        world.sources.rename(Citekey("zq2019_tin"), Citekey("zq2019_tin_moved"), Creator.unrecorded)(using
          Granted.LibraryWrite(Principal.Local)
        )
      )
      val rig = Rig(world, Set.empty)
      val started = value(rig.start(enrich, RunJobs.Target("zq2019_tin")))
      assertEquals(started.row.target, RunJobs.Target("zq2019_tin_moved"))
      assertEquals(started.row.specification.citekey, Some(RunJobs.Citekey("zq2019_tin_moved")))
      assertEquals(
        rig.start(enrich, RunJobs.Target("zq2999_absent")).left.map(_.toVector),
        Left(Vector(Source.Problem.Missing(Citekey("zq2999_absent"))))
      )
      assertEquals(value(world.storage.runs.listed).map(_.row.id), Vector(started.row.id))
    }

  test("a start refuses a missing article except for compile-article, and a goal or named goal not there"):
    withWorld { world =>
      CompileWorkflowContract.seed(world)
      val rig = Rig(world, Set.empty)
      assertEquals(
        rig.start(review, RunJobs.Target("zq-absent")).left.map(_.toVector),
        Left(Vector(Article.Problem.Missing(Slug("zq-absent"))))
      )
      assertEquals(
        rig.start(currency, RunJobs.Target("zq-no-goal")).left.map(_.toVector),
        Left(Vector(GoalRecordService.Refused.Missing(Goal.Slug("zq-no-goal"))))
      )
      assertEquals(
        rig.start(enrich, RunJobs.Target("zq2019_tin"), Some(RunJobs.Goal("zq-no-goal"))).left.map(_.toVector),
        Left(Vector(GoalRecordService.Refused.Missing(Goal.Slug("zq-no-goal"))))
      )
      assertEquals(value(world.storage.runs.listed), Vector.empty)
      val compiled = value(rig.start(compile, RunJobs.Target("zq-absent")))
      assertEquals(compiled.row.target, RunJobs.Target("zq-absent"))
      written(world)
      assert(rig.start(review, RunJobs.Target("zq-tin")).isRight)
      val goaled = value(rig.start(currency, RunJobs.Target("zq-goal")))
      assertEquals(goaled.row.specification.goal, Some(RunJobs.Goal("zq-goal")))
      val named = value(rig.start(enrich, RunJobs.Target("zq2020_wreck"), Some(RunJobs.Goal("zq-goal"))))
      assertEquals(named.row.specification.goal, Some(RunJobs.Goal("zq-goal")))
      assertEquals(value(world.storage.runs.listed).size, 4)
    }

  test("a start refuses a role, or an overridden role, with no usable model before any run row"):
    withWorld { world =>
      CompileWorkflowContract.seed(world)
      written(world)
      val rig = Rig(world, Set(AgentRole.Skeptic))
      assertEquals(
        rig.start(review, RunJobs.Target("zq-tin")).left.map(_.toVector),
        Left(Vector(RunOptions.Refused.NoModel(AgentRole.Skeptic)))
      )
      assertEquals(
        rig
          .start(
            enrich,
            RunJobs.Target("zq2019_tin"),
            params = RunJobs.Document("""{"modelFor":[{"role":"skeptic","model":"local:review-fixture"}]}""")
          )
          .left
          .map(_.toVector),
        Left(Vector(RunOptions.Refused.NoModel(AgentRole.Skeptic)))
      )
      assertEquals(value(world.storage.runs.listed), Vector.empty)
      assert(rig.start(enrich, RunJobs.Target("zq2019_tin")).isRight)
    }

object RunStartContract:
  private given Creator = Creator.unrecorded
  def value[A](answer: Either[Problems, A]): A = ResearchWorkflowContract.value(answer)

  def enrich: RunJobs.Pipeline = RunJobs.Pipeline("enrich-source")
  def review: RunJobs.Pipeline = RunJobs.Pipeline("review-article")
  def compile: RunJobs.Pipeline = RunJobs.Pipeline("compile-article")
  def currency: RunJobs.Pipeline = RunJobs.Pipeline("currency-check")

  def definitions: Vector[WorkflowDefinition] = Vector(
    EnrichSource.definition,
    ReviewArticle.definition,
    CompileArticle.definition,
    CurrencyCheck.definition
  )

  def written(world: ResearchWorkflowContract.World): Unit =
    val _ = value(
      world.writing.put(
        CompileWorkflowContract.slug,
        CompileWorkflowContract.existing,
        WritingService.Gate.Lenient,
        summon[Creator]
      )(using Granted.ResearchWrite(Principal.Local))
    )

  final class Rig(world: ResearchWorkflowContract.World, unusable: Set[AgentRole]) extends SharedCapability:
    private val models = new RunAdmission.Models:
      def usable(request: RunService.Request, role: AgentRole, options: RunOptions): Either[Problems, Unit] =
        if unusable.contains(role) then Left(NonEmptyVector.one[Problem](RunOptions.Refused.NoModel(role)))
        else Right(())
    private val admission =
      RunAdmission(ServerRunTargets(world.sources, world.articles, world.goals, None), models, RunOptionsParser)
    private val workflows = new Engine.Workflows:
      def pipelines: Set[RunJobs.Pipeline] =
        definitions.map(definition => RunJobs.Pipeline.lift.carried(definition.id)).toSet
      override def specification(request: RunService.Request): RunJobs.Specification =
        definitions
          .filter(definition => RunJobs.Pipeline.lift.carried(definition.id) == request.pipeline)
          .foldLeft(request.specification)((before, definition) =>
            definition.target.specification(request.target, before)
          )
      override def validate(request: RunService.Request): Either[Problems, RunService.Request] =
        admission.admitted(request, definitions)
      def run(record: RunService.Record, steps: RunSteps): Either[RunSteps.Halt, Unit] =
        throw AssertionError("a start-admission rig never runs a workflow")
    private val engine: Engine = Engine(
      world.storage.runs,
      world.storage.journal,
      world.storage.leases,
      workflows,
      world.clock,
      SharedMemory(),
      RunErrors(ResearchAnswers(), RunServiceContract.ids(world.clock), EnrichmentWording()),
      RunSupervisorFixture.watchdog
    )
    private val lease: Lease =
      value(world.storage.leases.takeOver(Lease.Name.agents, Lease.Owner("start:1"), Lease.Ttl(300L)))

    def start(
        pipeline: RunJobs.Pipeline,
        target: RunJobs.Target,
        goal: Option[RunJobs.Goal] = None,
        params: RunJobs.Document = RunJobs.Document("{}")
    ): Either[Problems, RunService.Record] =
      engine.start(
        lease,
        RunService.Request(
          pipeline,
          target,
          params,
          RunJobs.Dry.No,
          starter = Some(Principal.Local),
          specification = RunJobs.Specification.empty.modify(_.goal).setTo(goal)
        )
      )
