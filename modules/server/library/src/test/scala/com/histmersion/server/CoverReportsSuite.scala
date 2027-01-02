package com.histmersion
package server

import api.media.covers.MediaCovers
import domain.media.assets.{Asset, Bytes, Mime}
import domain.media.covers.{
  CoverCandidates,
  CoverChoice,
  CoverReports,
  CoverRun,
  OpenLibrary,
  OpenLibraryService,
  SourcePictures
}
import domain.media.figures.IllustrationService
import kernel.boundary.text.Show.shown

import munit.FunSuite

final class CoverReportsSuite extends FunSuite:
  private def request = CoverRun.Request(
    CoverCandidates.Query(None, CoverCandidates.Refresh.Reuse, CoverCandidates.Limit(20)),
    OpenLibraryService.Mode.Preview,
    covers = CoverRun.Include.Yes,
    illustrations = CoverRun.Include.Yes,
    None,
    AssetServiceContract.creator
  )

  test("cover reports retain Calibre identity wording and count each source once across roles"):
    val source = AssetServiceContract.source
    val report = CoverReports(LibraryAnswers()).report(
      request,
      CoverRun.Report(
        Vector(
          CoverRun.Entry
            .Cover(source, SourcePictures.Result.Preview(CoverChoice.Pick.Calibre(CoverChoice.Local("42")))),
          CoverRun.Entry.Illustration(source, IllustrationService.Selection.Skipped(IllustrationService.Reason.NoFit))
        )
      )
    )
    assertEquals(report.sources, MediaCovers.Count(1))
    assertEquals(report.covers, MediaCovers.Count(1))
    assertEquals(report.illustrations, MediaCovers.Count(0))
    assertEquals(report.lines.map(_.detail.shown), Vector("Calibre id 42"))
    assertEquals(report.skipped.map(_.key.shown), Vector("illustration: no figure fit to illustrate it"))
    assert(report.skipped.forall(_.allowed == MediaCovers.Flag(literal = true)))

  test("cover refusals preserve their exact categories, counts and deterministic key ties"):
    val report = CoverReports(LibraryAnswers()).report(
      request,
      CoverRun.Report(
        Vector(
          CoverRun.Entry.Cover(Asset.Source("one"), SourcePictures.Result.Skipped(OpenLibrary.Reason.Missing)),
          CoverRun.Entry.Cover(Asset.Source("two"), SourcePictures.Result.Skipped(OpenLibrary.Reason.Missing)),
          CoverRun.Entry.Cover(
            Asset.Source("three"),
            SourcePictures.Result.Skipped(OpenLibrary.Reason.Oversized(Bytes.Size(9000000L)))
          ),
          CoverRun.Entry
            .Cover(Asset.Source("four"), SourcePictures.Result.Skipped(OpenLibrary.Reason.NotImage(Mime("text/html"))))
        )
      )
    )
    assertEquals(
      report.skipped.map(_.key.shown),
      Vector(
        "cover: Open Library has no cover",
        "cover: Open Library answered text/html, not an image",
        "cover: cover of 9000000 bytes is larger than media.max-bytes"
      )
    )
    assertEquals(report.skipped.map(_.n), Vector(MediaCovers.Count(2), MediaCovers.Count(1), MediaCovers.Count(1)))
    assertEquals(report.failed, Vector.empty)

  test("Calibre missing-book and missing-cover skips are named categories, one each"):
    val report = CoverReports(LibraryAnswers()).report(
      request,
      CoverRun.Report(
        Vector(
          CoverRun.Entry
            .Cover(Asset.Source("one"), SourcePictures.Result.LocalSkipped(SourcePictures.Local.Reason.MissingCover)),
          CoverRun.Entry
            .Cover(Asset.Source("two"), SourcePictures.Result.LocalSkipped(SourcePictures.Local.Reason.MissingBook))
        )
      )
    )
    assertEquals(
      report.skipped.map(_.key.shown),
      Vector("cover: Calibre id not in the library", "cover: no cover file in Calibre, no ISBN")
    )
    assertEquals(report.skipped.map(_.n), Vector(MediaCovers.Count(1), MediaCovers.Count(1)))
    assertEquals(report.covers, MediaCovers.Count(0))
    assertEquals(report.failed, Vector.empty)

  test("a bounded oversized download is skipped without inventing its unread length"):
    val report = CoverReports(LibraryAnswers()).report(
      request,
      CoverRun.Report(
        Vector(
          CoverRun.Entry.Cover(
            Asset.Source("one"),
            SourcePictures.Result.Skipped(OpenLibrary.Reason.DownloadLimit)
          )
        )
      )
    )
    assertEquals(report.skipped.map(_.key.shown), Vector("cover: cover is larger than media.max-bytes"))
    assertEquals(report.skipped.map(_.n), Vector(MediaCovers.Count(1)))
    assertEquals(report.covers, MediaCovers.Count(0))
    assertEquals(report.failed, Vector.empty)
