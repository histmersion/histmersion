package com.histmersion
package server

import api.library.Citekey
import api.library.collections.{Collection, CollectionsOperations}
import domain.kernel.principal.Principal
import domain.kernel.problem.Outcome

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

final class LocalCollectionsSuite extends FunSuite:
  private def item: Collection.Provided = Collection.Provided(
    Collection.Id("7"),
    Collection.Metadata(
      title = Some(Collection.Text("A local atlas")),
      authors = Vector(Collection.Text("Ada Writer")),
      published = Some(Collection.Text("2001-01-01")),
      publisher = Some(Collection.Text("Crafted Press")),
      description = Some(Collection.Text("<p>A description.</p>")),
      tags = Vector.empty,
      identifiers = Map.empty
    ),
    Vector(Collection.Text("pdf")),
    Collection.Flag(literal = false)
  )

  test("local metadata imports and audits work with no server collection registered"):
    val composition = TestComposition(LibraryOracleServer.bundled, Vector.empty, TestComposition.owner).composition
    val routes = composition.collectionsHandlers
    assertEquals(composition.collections.list, Right(Vector.empty))
    val received = routes
      .answer(CollectionsOperations.CalibreReceive, Collection.Receive(item, None), Principal.Local)
      .fold(problems => fail(problems.toString), identity)
    assertEquals(received.citekey, Citekey("writer2001_local"))
    assertEquals(received.job, None)
    val audit = routes
      .answer(CollectionsOperations.CalibreAudit, Collection.Snapshot(Vector(item)), Principal.Local)
      .fold(problems => fail(problems.toString), identity)
    assertEquals(audit.checked, Collection.Count(1L))
    assertEquals(audit.findings, Vector.empty)
    assertEquals(
      routes
        .answer(CollectionsOperations.CalibreAudit, Collection.Snapshot(Vector.empty), Principal.Local)
        .map(_.findings.map(_.codes)),
      Right(Vector(Vector(Collection.Text("Missing"))))
    )

  test("local helper permissions and lending refusals precede source writes"):
    val composition = TestComposition(LibraryOracleServer.bundled, Vector.empty, TestComposition.owner).composition
    val routes = composition.collectionsHandlers
    val asked = Collection.Receive(item, Some(Citekey("zq_local")))
    assertEquals(
      routes.answer(CollectionsOperations.CalibreReceive, asked, Principal.Anonymous).left.map(_.head.outcome),
      Left(Outcome.Refused)
    )
    assertEquals(
      routes
        .answer(CollectionsOperations.CalibreAudit, Collection.Snapshot(Vector(item)), Principal.Anonymous)
        .left
        .map(_.head.outcome),
      Left(Outcome.Refused)
    )
    val lent = asked.modify(_.item.lendingOnly).setTo(Collection.Flag(literal = true))
    assertEquals(
      routes.answer(CollectionsOperations.CalibreReceive, lent, Principal.Local).left.map(_.head.outcome),
      Left(Outcome.Refused)
    )
    assertEquals(composition.sources.citekeys, Right(Vector.empty))
