package com.histmersion
package server

import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.media.assets.Name

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

final class CoverCandidatesCompositionSuite extends FunSuite:
  test("production composition exposes the owning cover and illustration candidate service"):
    val fixture = TestLibraryComposition.Boot(TestLibraryDefaults.bundled, Vector.empty, TestLibraryDefaults.owner)
    fixture.library.set(CoverCandidatesContract.library)
    val composition = fixture.composition
    val query = CoverCandidatesContract.query
    assertEquals(composition.coverCandidates.covers(query).map(_.map(_.source)), Right(CoverCandidatesContract.names))
    assertEquals(composition.coverCandidates.illustrations(query), Right(Vector.empty))
    given Granted.MediaWrite = Granted.MediaWrite(Principal.Local)
    val source = CoverCandidatesContract.names.head
    val _ = composition.assets
      .addFigures(
        source,
        Vector(AssetServiceContract.figure(Name("figure.png"), 1)),
        CoverCandidatesContract.creator
      )
      .fold(problems => fail(problems.toString), identity)
    assertEquals(composition.coverCandidates.illustrations(query), Right(Vector(source)))
    assertEquals(composition.coverCandidates.covers(query.modify(_.only).setTo(Some(source))).map(_.size), Right(1))
