package com.histmersion
package server

import api.kernel.problem.Problem as WireProblem
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Outcome
import domain.media.assets.{Bytes, Mime, Name, NewFigure}
import domain.media.figures.IllustrationService

import munit.FunSuite

final class IllustrationCompositionSuite extends FunSuite:
  test("a stale illustration explains the source conflict through the server problem boundary"):
    val problem = IllustrationService.Problem.Changed(AssetServiceContract.source)
    assertEquals(problem.outcome, Outcome.Conflict)
    assertEquals(
      ResearchAnswers().wire(problem),
      WireProblem(
        WireProblem.Group("media"),
        WireProblem.Case("Changed"),
        WireProblem.Text(
          "the figures or converted text of 'zqfig2001_tell' changed while its illustration was being prepared; try again"
        )
      )
    )

  test("the server selects illustrations with its assembled owners, configured policy and thumbnail fallback"):
    val composition = TestResearchComposition(TestResearchDefaults.bundled, Vector.empty, TestResearchDefaults.owner)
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
