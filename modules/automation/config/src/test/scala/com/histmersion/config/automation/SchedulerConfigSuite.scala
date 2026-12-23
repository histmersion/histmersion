package com.histmersion
package config.automation

import domain.automation.scheduler.{Pass, Ranking}
import domain.automation.workflows.ManagerKindDefinition.JobType

import munit.FunSuite
import org.ekrich.config.{Config, ConfigFactory}

final class SchedulerConfigSuite extends FunSuite:
  private def configured(changed: String): Config =
    ConfigFactory
      .parseString(changed)
      .withFallback(ConfigFactory.parseString("""
        histmersion.agents {
          max-concurrent-runs = 4
          seed.min-sources = 5
          scheduler {
            strategy = type-balanced
            aging-hours = 24
            max-wait-hours = 72
            min-share = 0.05
            type-weights = "review=3, enrich=3"
            type-priorities = "review=9, enrich=3"
            pool-overcommit = 2
            gathering-slots = 1
            share-window = 100
          }
        }
      """))
      .resolve()

  private def known: Vector[JobType] = Vector(
    JobType(JobType.Wire("review"), JobType.Label("review"), JobType.Priority(1), JobType.Weight(1)),
    JobType(JobType.Wire("enrich"), JobType.Label("enrich"), JobType.Priority(1), JobType.Weight(1))
  )

  test("the bundled scheduler: type-balanced, a 5 % share (50 permille), overcommit 2 as 200 %, the job types parsed"):
    val settings = SchedulerConfig
      .read(configured(""))
      .fold(problem => fail(problem.toString), identity)
      .settings(known)
      .fold(problems => fail(problems.toString), identity)
    assertEquals(settings.ranking.strategy, Ranking.Strategy.TypeBalanced)
    assertEquals(settings.ranking.minShare, Ranking.Permille(50))
    assertEquals(settings.overcommit, Pass.Percent(200))
    assertEquals(settings.maxRuns, Pass.Places(4))
    assertEquals(settings.ranking.weights.get(JobType.Wire("review")), Some(JobType.Weight(3)))
    assertEquals(settings.ranking.priorities.get(JobType.Wire("enrich")), Some(JobType.Priority(3)))

  test("the plan pools' caps are their max-calls-in-flight, named as the billing names the pools"):
    val read = SchedulerConfig
      .poolCaps(
        ConfigFactory.parseString(
          """histmersion.agents.quota { claude-plan.max-calls-in-flight = 2, chatgpt-plan.max-calls-in-flight = 1 }"""
        )
      )
      .fold(problem => fail(problem.toString), identity)
    assertEquals(read, Map(Pass.Pool("claude-plan") -> Pass.Places(2), Pass.Pool("chatgpt-plan") -> Pass.Places(1)))

  test("an unknown strategy or job type is refused, not dropped"):
    val strategy = SchedulerConfig
      .read(configured("histmersion.agents.scheduler.strategy = fastest"))
      .fold(problem => fail(problem.toString), identity)
      .settings(known)
    assert(strategy.isLeft, strategy.toString)
    val job = SchedulerConfig
      .read(configured("""histmersion.agents.scheduler.type-weights = "sweep=2""""))
      .fold(problem => fail(problem.toString), identity)
      .settings(known)
    assert(
      job.left.exists(_.toVector.exists {
        case Ranking.Refused.UnknownJob(_, _) => true
        case _                                => false
      }),
      job.toString
    )
    assertEquals(
      SchedulerConfig
        .read(configured("histmersion.agents.scheduler.strategy = goal-first"))
        .flatMap(read => Right(read.settings(known).map(_.ranking.strategy))),
      Right(Right(Ranking.Strategy.GoalFirst))
    )
