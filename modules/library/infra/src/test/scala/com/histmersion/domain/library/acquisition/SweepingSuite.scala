package com.histmersion
package domain.library.acquisition

import domain.automation.subjects.{Goal, SubjectService, SubjectState}
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.library.LibraryState
import domain.library.sources.{Samples, SourceService}
import util.database.SharedMemory
import util.nonempty.NonEmptyVector
import util.runtime.Live

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.LocalDate

final class SweepingSuite extends FunSuite:
  private inline given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
  private def value[A](answer: Either[Problems, A]): A = answer.fold(problems => fail(problems.toString), identity)

  final private class World:
    val memory = SharedMemory()
    val state = memory.cell(CandidateService.State.empty)
    private val clock = Samples.site.clock
    val candidates = CandidateService.InMemory(state, clock)
    val goal = Worklist.Goal("zq-tin")
    private val watch = Candidate.WatchKey(
      goal,
      Candidate.WatchKind.Query,
      Candidate.Subject("Synthetic tin"),
      Candidate.Index("openalex")
    )
    val sweep: Sweeping = Sweeping(
      candidates,
      SourceService.InMemory(memory.cell(LibraryState.empty), Samples.site),
      SubjectService.InMemory(
        memory.cell(
          SubjectState.empty
            .modify(_.goals)
            .setTo(
              Vector(
                Goal(Goal.Slug.lift.carried(goal), Goal.Title("Synthetic tin"), Goal.Status.Planned)
              )
            )
        )
      ),
      Sweeping.Known(Map.empty),
      WorklistService.InMemory(memory.cell(WorklistService.State.empty), clock),
      Searching.Known(Map(watch -> Vector(Work.empty(Work.Doi("10.5555/zq.tin")))), Map.empty),
      Live.fixed(
        Sweeping.Settings(
          Vector(Candidate.Index("openalex")),
          Sweeping.Lookback(365),
          Searching.Limit(25),
          sources = Sweeping.Most(12),
          authors = Sweeping.Most(2),
          storedAuthors = Sweeping.Most(8),
          abstractChars = Candidate.Abstract.Chars(2000)
        )
      ),
      clock
    )
    def today: LocalDate = LocalDate.now(clock)

  test("preparation leaves candidate rows and watch watermarks untouched until publication"):
    val world = World()
    val read = value(world.sweep.prepared(world.goal, Recheck.Mode.Apply, Creator.unrecorded))
    assertEquals(world.state.get(), CandidateService.State.empty)
    assertEquals(read.candidates.size, 1)
    val report = value(world.sweep.publication.publish(read))
    assertEquals(report.unseen, Candidate.Count(1))
    assertEquals(world.state.get().candidates.size, 1)
    assertEquals(world.state.get().watches.flatMap(_.watermark), Vector(world.today))
    val again = value(world.sweep.sweep(world.goal, Recheck.Mode.Apply, Creator.unrecorded))
    assertEquals(again.added, Candidate.Count(0))
    assertEquals(again.again, Candidate.Count(1))
    assertEquals(world.state.get().candidates.size, 1)

  test("a dry preparation and publication write neither candidates nor watches"):
    val world = World()
    val read = value(world.sweep.prepared(world.goal, Recheck.Mode.DryRun, Creator.unrecorded))
    assertEquals(read.candidates.size, 1)
    val report = value(world.sweep.publish(read))
    assertEquals(report.added, Candidate.Count(1))
    assertEquals(report.unseen, Candidate.Count(0))
    assertEquals(world.state.get(), CandidateService.State.empty)

  test("candidate and watch publication joins and rolls back with its caller transaction"):
    val world = World()
    val read = value(world.sweep.prepared(world.goal, Recheck.Mode.Apply, Creator.unrecorded))
    val failure: Problems = NonEmptyVector.one(Sweeping.Problem.Missing(world.goal))
    val rolled = world.memory.atomically {
      world.sweep.publish(read).flatMap(_ => Left(failure))
    }
    assertEquals(rolled, Left(failure))
    assertEquals(world.state.get(), CandidateService.State.empty)
