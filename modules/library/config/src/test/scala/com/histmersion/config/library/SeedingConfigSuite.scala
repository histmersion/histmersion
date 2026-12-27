package com.histmersion
package config.library

import domain.library.managers.Seeding

import munit.FunSuite
import org.ekrich.config.ConfigFactory

final class SeedingConfigSuite extends FunSuite:
  private def read(block: String) =
    SeedingConfig.settings(ConfigFactory.parseString(s"histmersion.agents.scheduler {\n$block\n}"))

  test("the seeding reads its three scheduler keys beside the scheduler's other settings"):
    assertEquals(
      read("""seed-goals-per-tick = 2
             |seed-every-hours = 24
             |seed-ingest-per-goal = 5
             |strategy = type-balanced""".stripMargin),
      Right(
        Seeding.Settings(
          goalsPerTick = Seeding.Count(2),
          everyHours = Seeding.Hours(24),
          ingestPerGoal = Seeding.Count(5)
        )
      )
    )

  test("zero goals per tick turns the seeding off and zero works per goal queues none"):
    assertEquals(
      read("""seed-goals-per-tick = 0
             |seed-every-hours = 1
             |seed-ingest-per-goal = 0""".stripMargin),
      Right(
        Seeding.Settings(
          goalsPerTick = Seeding.Count(0),
          everyHours = Seeding.Hours(1),
          ingestPerGoal = Seeding.Count(0)
        )
      )
    )

  test("a negative count, a cadence under an hour, a word or a missing key is refused"):
    assert(read("seed-goals-per-tick = -1\nseed-every-hours = 24\nseed-ingest-per-goal = 5").isLeft)
    assert(read("seed-goals-per-tick = 2\nseed-every-hours = 0\nseed-ingest-per-goal = 5").isLeft)
    assert(read("seed-goals-per-tick = 2\nseed-every-hours = 24\nseed-ingest-per-goal = -3").isLeft)
    assert(read("seed-goals-per-tick = some\nseed-every-hours = 24\nseed-ingest-per-goal = 5").isLeft)
    assert(read("seed-goals-per-tick = 2\nseed-ingest-per-goal = 5").isLeft)
