package com.histmersion
package server

import config.settings.Layers
import domain.automation.agents.{Engine, Lease, RunRead, RunRetention, RunSupervisor}
import domain.kernel.paging.Paging
import util.http.Http
import util.jobs.RunJobs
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
        Engine.Width(4),
        Some(RunRetention(keep = Duration.ofDays(30), every = Duration.ofMinutes(60)))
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

  test("trace retention reloads and a malformed policy retains the installed generation"):
    given Http = TestComposition.offline
    val before = Layers
      .of(LibraryOracleServer.bundled, Layers.UserFile.none, Map.empty)
      .fold(problems => fail(problems.toString), identity)
    val graph = Graph[Layers, Http^{}](before, TestComposition.clock)
    val policy = Composition.runSupervision(graph).fold(problems => fail(problems.toString), identity)
    val after = before
      .withUserText("histmersion.agents.trace { keep-messages-days = 2, prune-every-minutes = 3 }")
      .fold(problems => fail(problems.toString), identity)
    val keys = Set(Plan.Key("histmersion.agents.trace"))
    assert(graph.reload(after, keys, Duration.ZERO).isRight)
    assertEquals(policy.current.retention, Some(RunRetention(keep = Duration.ofDays(2), every = Duration.ofMinutes(3))))
    val generation = graph.generation
    val invalid = after
      .withUserText("histmersion.agents.trace.keep-messages-days = invalid")
      .fold(problems => fail(problems.toString), identity)
    assert(graph.reload(invalid, keys, Duration.ZERO).isLeft)
    assertEquals(graph.generation, generation)
    assertEquals(policy.current.retention, Some(RunRetention(keep = Duration.ofDays(2), every = Duration.ofMinutes(3))))
    val disabled = after
      .withUserText("histmersion.agents.trace.keep-messages-days = 0")
      .fold(problems => fail(problems.toString), identity)
    assert(graph.reload(disabled, keys, Duration.ZERO).isRight)
    assertEquals(policy.current.retention, None)
    graph.close()

  test("run document bounds reload atomically without replacing the storage adapter"):
    given Http = TestComposition.offline
    val before = Layers
      .of(LibraryOracleServer.bundled, Layers.UserFile.none, Map.empty)
      .fold(problems => fail(problems.toString), identity)
    val graph = Graph[Layers, Http^{}](before, TestComposition.clock)
    val documents = Composition.runDocuments(graph).fold(problems => fail(problems.toString), identity)
    val number = RunJobs.Document("12345.678")
    assert(documents.canonical(number).isRight)
    val after = before
      .withUserText("""histmersion.agents.run-documents {
      integer-digits = 4
      fractional-digits = 2
      max-bytes = 20
    }""")
      .fold(problems => fail(problems.toString), identity)
    val keys = Set(Plan.Key("histmersion.agents.run-documents"))
    assert(graph.reload(after, keys, Duration.ZERO).isRight)
    assert(documents.canonical(number).isLeft)
    assert(documents.canonical(RunJobs.Document("1234.56")).isRight)
    val generation = graph.generation
    val invalid = after
      .withUserText("histmersion.agents.run-documents.max-bytes = 0")
      .fold(problems => fail(problems.toString), identity)
    assert(graph.reload(invalid, keys, Duration.ZERO).isLeft)
    assertEquals(graph.generation, generation)
    assert(documents.canonical(number).isLeft)
    graph.close()

  test("run listing limits reload atomically and invalid bounds retain the installed generation"):
    given Http = TestComposition.offline
    val before = Layers
      .of(LibraryOracleServer.bundled, Layers.UserFile.none, Map.empty)
      .fold(problems => fail(problems.toString), identity)
    val graph = Graph[Layers, Http^{}](before, TestComposition.clock)
    val policy = Composition.runReading(graph).fold(problems => fail(problems.toString), identity)
    val after = before
      .withUserText("""histmersion {
      limits { search = 2, max-page = 3 }
      agents.run-facet-values = 4
    }""")
      .fold(problems => fail(problems.toString), identity)
    val keys = Set(Plan.Key("histmersion.limits"), Plan.Key("histmersion.agents.run-facet-values"))
    assert(graph.reload(after, keys, Duration.ZERO).isRight)
    assertEquals(
      policy.current,
      RunRead.Settings(page = Paging.Size(2), most = Paging.Size(3), facets = Paging.Size(4))
    )
    val installed = policy.current
    val generation = graph.generation
    val invalid =
      after.withUserText("histmersion.agents.run-facet-values = 0").fold(problems => fail(problems.toString), identity)
    assert(graph.reload(invalid, keys, Duration.ZERO).isLeft)
    assertEquals(graph.generation, generation)
    assertEquals(policy.current, installed)
    graph.close()
