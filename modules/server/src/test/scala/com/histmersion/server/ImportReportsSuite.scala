package com.histmersion
package server

import api.media.imports.MediaImport
import domain.kernel.creator.Creator
import domain.kernel.rights.{Attribution, Licence}
import domain.media.assets.{Asset, DisplayedPicture, MediaRole, PictureTarget}
import domain.media.imports.{
  CollectionImport,
  ImportReports,
  ImportTarget,
  LicencePolicy,
  MediaImporter,
  MediaJobs,
  MediaRecord
}
import kernel.boundary.text.Show.shown

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec
import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import scala.io.Source

final class ImportReportsSuite extends FunSuite:
  private def original: Vector[MediaImport.Report] =
    val source = Source.fromResource("oracle/media/imports.txt")
    val body = try source.mkString
    finally source.close()
    "(?ms)^report: (\\{.*?^\\})".r
      .findAllMatchIn(body)
      .map(found => Option(found.group(1)).getOrElse(fail("no report body")))
      .filter(body =>
        readFromString[Json](body)(using JsonCodec.jsonValueCodec).asObject.exists(_("provider").nonEmpty)
      )
      .map(body => readFromString[MediaImport.Report](body))
      .toVector

  test("every original import report decodes without an answer update and round trips"):
    val reports = original
    assertEquals(reports.size, 28)
    reports.foreach(report => assertEquals(readFromString[MediaImport.Report](writeToString(report)), report))

  test("the original Commons dry run keeps master's report wording and refusal visibility"):
    val report = original.head
    assertEquals(
      MediaImport.markdown(report).shown,
      Vector(
        "# Media import · Wikimedia Commons (dry run — nothing stored)",
        "",
        "**Asked about:** 1 place/event · 2 Wikidata items · 2 picture statements · 2 files  ",
        "**By provider:** Wikimedia Commons 2  ",
        "**By role:** image 1 · plan 1",
        "",
        "| licence | files | allowed |",
        "|---|---|---|",
        "| `CC-BY-NC-SA-4.0` | 1 | **no** |",
        "| `CC-BY-SA-2.5` | 1 | yes |",
        "",
        "**Not stored**",
        "- licence cc-by-nc-sa not allowed for wikimedia-commons: 1",
        "",
        "**Not asked yet:** 7 places/events"
      ).mkString("\n")
    )

  test("Own accounting retains refused files and role statements and totally orders tied reasons"):
    val credit = Attribution.Credit.from("Museum").toOption.get
    val rights = Attribution.cc0(None, credit, Licence.Url("https://creativecommons.org/publicdomain/zero/1.0/"))
    val record = MediaRecord(
      Asset.Key("kept"),
      MediaRecord.Title("Kept"),
      Asset.Url("https://example.test/kept"),
      image = None,
      thumbnail = None,
      original = None,
      Right(rights),
      Vector.empty,
      None,
      Vector.empty,
      None
    )
    val refused =
      record.modify(_.key).setTo(Asset.Key("refused")).modify(_.withheld).setTo(Some(MediaRecord.Withheld("withdrawn")))
    val target = PictureTarget.Event(PictureTarget.Id("event"))
    val uses = Vector(
      MediaImporter.Use(target, record, MediaRole.Image, None),
      MediaImporter.Use(target, record, MediaRole.Plan, None),
      MediaImporter.Use(target, refused, MediaRole.Image, None)
    )
    val plan = MediaImporter(
      MediaImporter.Rule.Own,
      LicencePolicy.of(Licence.AllowList("cc0")),
      MediaImporter.Limit(3),
      None
    ).plan(uses, Map.empty, Map.empty, Map.empty)
    val found = CollectionImport.Found(
      uses.map(use => CollectionImport.Statement(use, None, None, DisplayedPicture.Rank(0))),
      Vector.empty,
      Vector.empty,
      read = CollectionImport.Read(8),
      notTaken = Vector(CollectionImport.NotTaken("\uD800\uDC00"), CollectionImport.NotTaken("\uE000"))
    )
    val request = MediaJobs.Request(
      ImportTarget.Query(
        Asset.Provider("fixture"),
        ImportTarget.Selection.Events,
        None,
        ImportTarget.Limit(3),
        ImportTarget.Refresh.Reuse,
        None
      ),
      MediaJobs.Batch(3),
      CollectionImport.DryRun.Preview,
      creator = Creator.unrecorded,
      requester = Creator.unrecorded
    )
    val report = new ImportReports(ServerAnswers(), ImportReports.Samples(3)).report(
      request,
      MediaJobs.Report(Vector(CollectionImport.Report(found, plan, None, Vector.empty, Vector.empty))),
      MediaImporter.Rule.Own,
      LicencePolicy.of(Licence.AllowList("cc0")),
      CollectionImport.Context(Map.empty, Map.empty, Map.empty),
      pending = MediaImport.Count(0),
      batches = MediaImport.Count(0)
    )
    assertEquals(report.items, MediaImport.Count(8))
    assertEquals(report.statements, MediaImport.Count(3))
    assertEquals(report.files, MediaImport.Count(2))
    assertEquals(report.byRole.map(tally => tally.key.shown -> tally.n.shown), Vector("image" -> "2", "plan" -> "1"))
    assertEquals(report.rejected.map(_.key.shown), Vector("withdrawn", "\uE000", "\uD800\uDC00"))
    assertEquals(report.byLicence.map(_.allowed), Vector(MediaImport.Flag(literal = true)))
