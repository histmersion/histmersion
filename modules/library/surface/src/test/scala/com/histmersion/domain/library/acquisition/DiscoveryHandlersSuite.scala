package com.histmersion
package domain.library.acquisition

import api.library.acquisition.{Assessed, Discovered, DiscoveryOperations, Requested}
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.{Outcome, Problems}
import domain.kernel.time.Year
import domain.library.{LibraryHandlersSuite, LibraryState}
import domain.library.sources.{ArticleMentions, Body, SourceService}
import operations.grant.{Authorizer, Grant}
import util.identity.Ids
import util.nonempty.NonEmptyVector

import munit.FunSuite

import java.util.Random
import java.util.concurrent.atomic.AtomicReference

final class DiscoveryHandlersSuite extends FunSuite:
  final private class Unanswering extends Scholarly:
    private def refused: Problems = NonEmptyVector.one(
      Scholarly.Problem.Answered(
        Scholarly.Upstream.RetractionWatch,
        Scholarly.Address("http://zq.test/rw.csv"),
        Scholarly.Status(503),
        Scholarly.Said("busy")
      )
    )
    def search(asked: Scholarly.Search): Either[Problems, Vector[Work]] = Left(refused)
    def work(doi: Work.Doi): Either[Problems, Work] = Left(refused)
    def references(doi: Work.Doi): Either[Problems, Deposited.Listed] = Left(refused)
    def updates(doi: Work.Doi): Either[Problems, Vector[Assessment.Update]] = Left(refused)
    def citing(work: Work, since: Option[Year], limit: Scholarly.Limit): Either[Problems, Followup.Listed] =
      Left(refused)
    def article(page: Wikirefs.Page): Either[Problems, Wikirefs.Article] = Left(refused)
    def retractions(): Either[Problems, Retraction.Csv] = Left(refused)

  private def handled(grants: Set[Grant.Name]): (DiscoveryRoutes, Retraction.Mirror) =
    val clock = LibraryHandlersSuite.clock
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
    val scholarly = Unanswering()
    val assessments = AssessmentService.InMemory(AtomicReference(AssessmentService.State.empty), sources, clock)
    val mirror = Retraction.Mirror(scholarly, assessments, Scholarly.Address("http://zq.test/rw.csv"))
    val discovery = Discovery(
      sources,
      scholarly,
      assessments,
      Discovery.Settings(
        since = Year(1900L),
        searchLimit = Scholarly.Limit(25),
        followupsLimit = Scholarly.Limit(100),
        largest = Scholarly.Limit(500),
        assessment = Assessment.Settings(Work.Count(50), Work.Count(3), Year(2018L))
      )
    )
    val policy = new Authorizer.Policy:
      def permits(principal: Principal): Set[Grant.Name] = grants
    (DiscoveryRoutes(DiscoveryControllers(discovery, mirror), Authorizer(policy)), mirror)

  private def outcomes[A](answer: Either[Problems, A]): Option[Vector[Outcome]] =
    answer.left.toOption.map(_.toVector.map(_.outcome))

  test("reads take the read grant, assessments and refreshes the write grant"):
    val (reader, _) = handled(Set(Grant.LibraryRead.name))
    val assess = Requested.Assessment(Discovered.Text("10.5555/zq.x"), None, None)
    assertEquals(
      outcomes(reader.answer(DiscoveryOperations.Assess, assess, Principal.Local)),
      Some(Vector(Outcome.Refused))
    )
    assertEquals(
      outcomes(reader.answer(DiscoveryOperations.Refresh, (), Principal.Local)),
      Some(Vector(Outcome.Refused))
    )
    assertEquals(
      reader.answer(DiscoveryOperations.Retractions, (), Principal.Local).map(_.rows),
      Right(Discovered.Count(0))
    )

  test("an upstream that refuses is a bad gateway; a blank query or a bad id is the asker's to fix"):
    val (handlers, _) = handled(Set(Grant.LibraryRead.name, Grant.LibraryWrite.name))
    assertEquals(
      outcomes(handlers.answer(DiscoveryOperations.Meta, Discovered.Text("10.5555/zq.x"), Principal.Local)),
      Some(Vector(Outcome.Unreachable))
    )
    assertEquals(
      outcomes(
        handlers.answer(DiscoveryOperations.Discover, (Discovered.Text(" "), None, None, None, None), Principal.Local)
      ),
      Some(Vector(Outcome.Usage))
    )
    assertEquals(
      outcomes(
        handlers.answer(
          DiscoveryOperations.Assess,
          Requested.Assessment(Discovered.Text("not an id!"), None, None),
          Principal.Local
        )
      ),
      Some(Vector(Outcome.Usage))
    )

  test("a refresh runs once asked, and a failed one is reported with the rows the mirror still holds"):
    val (handlers, mirror) = handled(Set(Grant.LibraryRead.name, Grant.LibraryWrite.name))
    assertEquals(
      handlers.answer(DiscoveryOperations.Refresh, (), Principal.Local).map(_.running),
      Right(Assessed.Running(literal = true))
    )
    val drained = mirror.drain()(using Granted.LibraryWrite(Principal.Local))
    assertEquals(outcomes(drained), Some(Vector(Outcome.Unreachable)))
    val after = handlers.answer(DiscoveryOperations.Retractions, (), Principal.Local)
    assertEquals(after.map(_.running), Right(Assessed.Running(literal = false)))
    assertEquals(
      after.map(_.error),
      Right(Some(Discovered.Text("Retraction Watch answered HTTP 503 at http://zq.test/rw.csv — busy")))
    )
