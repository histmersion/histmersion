package com.histmersion
package domain.library.acquisition

import api.library.acquisition.{
  AcquisitionOperations,
  Candidate as WireCandidate,
  Research as WireResearch,
  Worklist as WireWorklist
}
import domain.automation.subjects.{OpenWork, OpenWorkService}
import domain.kernel.paging.Paging
import domain.kernel.principal.Principal
import domain.kernel.problem.Outcome
import domain.library.{LibraryHandlersSuite, LibraryState}
import domain.library.sources.{ArticleMentions, Body, SourceService}
import operations.grant.{Authorizer, Grant}
import util.identity.Ids
import util.runtime.Live

import munit.FunSuite

import java.time.{Clock, Duration, Instant, ZoneOffset}
import java.util.Random
import java.util.concurrent.atomic.AtomicReference

final class AcquisitionHandlersSuite extends FunSuite:
  private def clock: Clock = Clock.fixed(Instant.parse("2026-12-06T10:15:30Z"), ZoneOffset.UTC)
  private def input: WireWorklist.New =
    WireWorklist.New(WireWorklist.Text("Get 10.5555/example"), None, None, None, None, None, None)
  private def handlers(grants: Set[Grant.Name], generation: Option[Attempt.Generation]): AcquisitionHandlers =
    val worklist = WorklistService.InMemory(AtomicReference(WorklistService.State.empty), clock)
    val candidates = CandidateService.InMemory(AtomicReference(CandidateService.State.empty), clock)
    val attempts = AttemptService.InMemory(AtomicReference(Map.empty), worklist)
    val sources = SourceService.InMemory(
      AtomicReference(LibraryState.empty),
      SourceService.Site(
        clock = clock,
        passages = LibraryHandlersSuite.limits,
        fullText = Body.Length(12),
        chunk = Body.Length(4000),
        mentions = ArticleMentions.Known(Map.empty),
        ids = Ids(clock, Random(7)),
        origin = LibraryHandlersSuite.origin
      )
    )
    val policy = new Authorizer.Policy:
      def permits(principal: Principal): Set[Grant.Name] = grants
    AcquisitionHandlers(
      AcquisitionControllers(
        worklist,
        candidates,
        attempts,
        clock,
        Live.fixed(
          Verdict.Settings(
            every = Duration.ofDays(7L),
            retry = Duration.ofHours(6L),
            giveUpChecks = Verdict.Failures(5),
            giveUpAfter = Duration.ofDays(14L)
          )
        ),
        Live.fixed(generation),
        Live.fixed(CandidateService.Limits(defaultSize = Paging.Size(20), maximum = Paging.Size(500))),
        AcquisitionFacts(sources, worklist, attempts),
        OpenWorkControllers(
          OpenWorkService.InMemory(AtomicReference(OpenWork.Snapshot.empty)),
          Live.fixed(Set.empty)
        )
      ),
      Authorizer(policy)
    )
  private def both: Set[Grant.Name] = Set(Grant.LibraryRead.name, Grant.LibraryWrite.name)

  test("reads and writes require their own grants; refused writes leave the list empty"):
    val service = handlers(Set(Grant.LibraryRead.name), Some(Attempt.Generation("fixture")))
    assertEquals(
      service.answer(AcquisitionOperations.Add, input, Principal.Local).left.toOption.map(_.toVector.map(_.outcome)),
      Some(Vector(Outcome.Refused))
    )
    assertEquals(service.answer(AcquisitionOperations.List, None, Principal.Local).map(_.items), Right(Vector.empty))
    val denied = handlers(Set.empty, None)
    assertEquals(
      denied.answer(AcquisitionOperations.List, None, Principal.Local).left.toOption.map(_.toVector.map(_.outcome)),
      Some(Vector(Outcome.Refused))
    )

  test("queue operations share validation, state transitions and return the removed record"):
    val service = handlers(both, Some(Attempt.Generation("fixture")))
    val added = service.answer(AcquisitionOperations.Add, input, Principal.Local).getOrElse(fail("add"))
    val done = WireWorklist.Edit(
      Some(WireWorklist.Status("done")),
      None,
      None,
      Some(WireWorklist.Reason("bought")),
      None,
      None,
      None
    )
    val closed = service.answer(AcquisitionOperations.Edit, (added.id, done), Principal.Local).getOrElse(fail("done"))
    assertEquals(closed.status, WireWorklist.Status("done"))
    assertEquals(service.answer(AcquisitionOperations.List, None, Principal.Local).map(_.items), Right(Vector.empty))
    assertEquals(service.answer(AcquisitionOperations.Remove, added.id, Principal.Local), Right(closed))
    assertEquals(
      service
        .answer(AcquisitionOperations.Remove, added.id, Principal.Local)
        .left
        .toOption
        .map(_.toVector.map(_.outcome)),
      Some(Vector(Outcome.NotFound))
    )

  test("unknown states and actors are rejected before writes"):
    val service = handlers(both, Some(Attempt.Generation("fixture")))
    assertEquals(
      service
        .answer(
          AcquisitionOperations.Mark,
          WireCandidate.Mark(Vector.empty, WireCandidate.State("wrong")),
          Principal.Local
        )
        .left
        .toOption
        .map(_.toVector.map(_.outcome)),
      Some(Vector(Outcome.Usage))
    )
    val wrong = WireWorklist.Edit(None, None, None, None, None, None, Some(WireWorklist.Actor("wrong")))
    assertEquals(
      service
        .answer(AcquisitionOperations.Edit, (WireWorklist.Id(1), wrong), Principal.Local)
        .left
        .toOption
        .map(_.toVector.map(_.outcome)),
      Some(Vector(Outcome.Usage))
    )

  test("research totals are computed before the who filter; ids without identifiers wait for the owner"):
    val service = handlers(both, Some(Attempt.Generation("fixture")))
    val added = service.answer(AcquisitionOperations.Add, input, Principal.Local).getOrElse(fail("add"))
    val prose = WireWorklist.New(WireWorklist.Text("A synthetic atlas"), None, None, None, None, None, None)
    val owner = service.answer(AcquisitionOperations.Add, prose, Principal.Local).getOrElse(fail("add"))
    val state = service
      .answer(
        AcquisitionOperations.State,
        (Some(WireResearch.Who("owner")), None, Some(WireResearch.Kind("acquisition"))),
        Principal.Local
      )
      .getOrElse(fail("state"))
    assertEquals(state.totals, WireResearch.Totals(WireCandidate.Count(1), WireCandidate.Count(1)))
    assertEquals(state.items.size, 1)
    assertEquals(
      service.answer(AcquisitionOperations.Why, added.id, Principal.Local).map(_.verdict),
      Right(WireResearch.Verdict.Unchecked(added.createdAt.getOrElse(fail("time"))))
    )
    assertEquals(
      service.answer(AcquisitionOperations.Why, owner.id, Principal.Local).map(_.verdict),
      Right(WireResearch.Verdict.NoIdentifier)
    )

  test("a missing fetch generation is an explicit unavailable result"):
    val service = handlers(both, None)
    val result =
      service.answer(AcquisitionOperations.State, (None, None, Some(WireResearch.Kind("acquisition"))), Principal.Local)
    assertEquals(result.left.toOption.map(_.toVector.map(_.outcome)), Some(Vector(Outcome.Unavailable)))

  test("decision, task and run reads do not depend on acquisition providers being connected"):
    val service = handlers(both, None)
    Vector("decision", "task", "run").foreach { value =>
      val kind = value match
        case "decision" => WireResearch.Kind("decision")
        case "task"     => WireResearch.Kind("task")
        case _          => WireResearch.Kind("run")
      assertEquals(
        service.answer(AcquisitionOperations.State, (None, None, Some(kind)), Principal.Local).map(_.items),
        Right(Vector.empty)
      )
    }

  test("an empty complete research state and every kind return empty totals"):
    val service = handlers(both, Some(Attempt.Generation("fixture")))
    Vector(None, Some(WireResearch.Kind("decision")), Some(WireResearch.Kind("task")), Some(WireResearch.Kind("run")))
      .foreach { kind =>
        val result = service.answer(AcquisitionOperations.State, (None, None, kind), Principal.Local)
        assertEquals(result.map(_.items), Right(Vector.empty))
      }

  test("candidate list normalizes a blank goal and a negative offset"):
    val service = handlers(both, Some(Attempt.Generation("fixture")))
    val page = service
      .answer(
        AcquisitionOperations.Candidates,
        (Some(WireWorklist.Goal(" ")), None, None, Some(WireCandidate.Offset(-3))),
        Principal.Local
      )
      .getOrElse(fail("list"))
    assertEquals(page.goal, None)
    assertEquals(page.offset, WireCandidate.Offset(0))
