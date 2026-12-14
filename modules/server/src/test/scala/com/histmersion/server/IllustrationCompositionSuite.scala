package com.histmersion
package server

import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.media.assets.{Bytes, Mime, Name, NewFigure}
import domain.media.figures.IllustrationService

import munit.FunSuite

final class IllustrationCompositionSuite extends FunSuite:
  test("the server selects illustrations with its assembled owners, configured policy and thumbnail fallback"):
    val composition = TestComposition(LibraryOracleServer.bundled, Vector.empty, TestComposition.owner).composition
    val creator = AssetServiceContract.creator
    val key = AssetServiceContract.key
    val source = AssetServiceContract.source
    given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
    given Granted.MediaWrite = Granted.MediaWrite(Principal.Local)
    val _ = composition.sources
      .put(key, AssetServiceContract.written, creator)
      .fold(problems => fail(problems.toString), identity)
    val figure = NewFigure(
      Name("fit.png"),
      Mime("image/png"),
      Bytes.from(Vector[Byte](1, 2, 3)),
      Some(NewFigure.Width(400)),
      Some(NewFigure.Height(300))
    )
    val _ =
      composition.assets.addFigures(source, Vector(figure), creator).fold(problems => fail(problems.toString), identity)
    val result = composition
      .illustrate(source, IllustrationService.Mode.Apply, creator)
      .fold(problems => fail(problems.toString), identity)
    result match
      case IllustrationService.Selection.Selected(asset) =>
        assertEquals(asset.figure, figure)
        assertEquals(asset.thumbnail, None)
        assertEquals(composition.pictures.thumbnail(asset.uid), Right(figure))
      case IllustrationService.Selection.Skipped(_) => fail("the fitting figure was not selected")
