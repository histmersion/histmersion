package com.histmersion
package server

import config.settings.Layers
import domain.automation.agents.{Engine, Lease, RunSupervisor}
import util.http.Http
import util.runtime.{Graph, Plan}

import munit.FunSuite

import java.time.Duration

final class RunSupervisionReloadSuite extends FunSuite:
  test("lease timings reload atomically and an invalid renewal leaves the prior policy installed"):
    given Http = TestComposition.offline
    val before = Layers
      .of(LibraryOracleServer.bundled, Layers.UserFile.none, Map.empty)
      .fold(problems => fail(problems.toString), identity)
    val graph = Graph[Layers, Http^{}](before, TestComposition.clock)
    val policy = Composition.runSupervision(graph).fold(problems => fail(problems.toString), identity)
    val after = before
      .withUserText("""histmersion.agents.lease {
      ttl-seconds = 20
      renew-every-seconds = 2
      stop-grace-seconds = 3
    }""")
      .fold(problems => fail(problems.toString), identity)
    val keys = Set(Plan.Key("histmersion.agents.lease"))
    assert(graph.reload(after, keys, Duration.ZERO).isRight)
    assertEquals(
      policy.current,
      RunSupervisor.Settings(
        RunSupervisor.Enabled.Off,
        Lease.Ttl(20L),
        Lease.Keeper.Grace.of(Duration.ofSeconds(3)),
        Duration.ofSeconds(2),
        Engine.Width(4)
      )
    )
    val installed = policy.current
    val generation = graph.generation
    val invalid = after
      .withUserText("""histmersion.agents.lease {
      ttl-seconds = 2
      renew-every-seconds = 2
      stop-grace-seconds = 9
    }""")
      .fold(problems => fail(problems.toString), identity)
    assert(graph.reload(invalid, keys, Duration.ZERO).isLeft)
    assertEquals(graph.generation, generation)
    assertEquals(policy.current, installed)
    graph.close()
