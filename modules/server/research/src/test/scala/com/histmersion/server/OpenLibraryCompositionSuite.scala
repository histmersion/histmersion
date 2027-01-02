package com.histmersion
package server

import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Outcome
import domain.media.assets.{Asset, Bytes, Mime}
import domain.media.covers.{CoverChoice, OpenLibraryService, SourcePictures}
import kernel.boundary.text.Show.shown
import util.http.{Header, Http, Response, Status, Url}
import util.storage.Content

import munit.FunSuite

import java.util.concurrent.atomic.AtomicReference

final class OpenLibraryCompositionSuite extends FunSuite:
  test("a stale Calibre fallback explains the source conflict at the server boundary"):
    val problem = SourcePictures.Problem.Changed(AssetServiceContract.source)
    assertEquals(problem.outcome, Outcome.Conflict)
    assertEquals(
      ResearchAnswers().wire(problem).text.shown,
      "the Calibre link of 'zqfig2001_tell' changed while its cover was being prepared; try again"
    )

  test("production composition acquires Open Library covers with its configured endpoints and owning services"):
    val requests = AtomicReference(Vector.empty[Url])
    val http = Http.scripted { request =>
      val _ = requests.updateAndGet(_ :+ request.url)
      Right(
        Response(
          Status(200),
          Vector(Header(Header.Name("Content-Type"), Header.Value("image/jpeg"))),
          Content.from(Vector[Byte](1, 2, 3).iterator)
        )
      )
    }
    val composition = TestResearchComposition
      .Boot(
        TestResearchDefaults.bundled + "\nhistmersion.media.covers.request-interval-ms = 0\nhistmersion.media.covers.open-library-url = \"https://covers.example.test\"\n",
        Vector.empty,
        TestResearchDefaults.owner,
        outbound = http
      )
      .composition
    val creator = AssetServiceContract.creator
    given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
    given Granted.MediaWrite = Granted.MediaWrite(Principal.Local)
    val _ = composition.sources
      .put(AssetServiceContract.key, AssetServiceContract.written, creator)
      .fold(problems => fail(problems.toString), identity)
    val result = composition
      .acquireSourceCover(
        AssetServiceContract.source,
        Vector(CoverChoice.Isbn("9781234567890")),
        None,
        OpenLibraryService.Mode.Apply,
        creator
      )
      .fold(problems => fail(problems.toString), identity)
    result match
      case SourcePictures.Result.Stored(asset) =>
        assertEquals(asset.figure.bytes, Bytes.from(Vector[Byte](1, 2, 3)))
        assertEquals(asset.figure.mime, Mime("image/jpeg"))
        assertEquals(
          asset.origin,
          Asset.Origin.Provider(
            Asset.Provider("open-library"),
            Asset.Key("isbn:9781234567890"),
            page = Some(Asset.Url("https://openlibrary.org/isbn/9781234567890")),
            original = Some(Asset.Url("https://covers.example.test/b/isbn/9781234567890-L.jpg"))
          )
        )
        assertEquals(composition.pictures.thumbnail(asset.uid).map(_.bytes), Right(asset.figure.bytes))
      case SourcePictures.Result.Preview(_) | SourcePictures.Result.Skipped(_) | SourcePictures.Result.LocalSkipped(_) |
          SourcePictures.Result.Failed(_) =>
        fail("the assembled acquisition did not store the cover")
    assertEquals(
      requests.get(),
      Vector(
        Url("https://covers.example.test/b/isbn/9781234567890-L.jpg?default=false"),
        Url("https://covers.example.test/b/isbn/9781234567890-M.jpg?default=false")
      )
    )
