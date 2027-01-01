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
import hearth.kindlings.optics.syntax.*
import munit.FunSuite

final class ImportReportsSuite extends FunSuite:
  private def commonsBy(provider: String): MediaImport.Report = readFromString[MediaImport.Report](
    """{"batches":0,"byLicence":[{"allowed":false,"key":"CC-BY-NC-SA-4.0","n":1},""" +
      """{"allowed":true,"key":"CC-BY-SA-2.5","n":1}],"byRole":[{"allowed":true,"key":"image","n":1},""" +
      """{"allowed":true,"key":"plan","n":1}],"categories":0,"dryRun":true,"failed":[],"files":2,"items":2,""" +
      s""""linked":0,"pending":7,"provider":"$provider","rejected":[{"allowed":true,""" +
      """"key":"licence cc-by-nc-sa not allowed for wikimedia-commons","n":1}],"revoked":[],"samples":[],""" +
      """"statements":2,"stored":0,"targets":1,"updated":0}"""
  )

  private def storedBy(provider: String): MediaImport.Report = readFromString[MediaImport.Report](
    """{"batches":2,"byLicence":[{"allowed":true,"key":"CC0-1.0","n":3}],"byRole":[],"categories":1,""" +
      """"dryRun":false,"failed":["one download timed out"],"files":3,"items":3,"linked":4,"pending":0,""" +
      s""""provider":"$provider","rejected":[],"revoked":["CC-BY-NC-4.0 on one kept picture"],"samples":[],""" +
      """"statements":3,"stored":2,"targets":2,"updated":1}"""
  )

  private def commons: MediaImport.Report = commonsBy("wikimedia-commons")
  private def stored: MediaImport.Report = storedBy("met-museum")

  private val providers: Vector[String] = Vector(
    "art-institute-chicago",
    "cleveland-museum",
    "europeana",
    "library-of-congress",
    "met-museum",
    "open-context",
    "pleiades",
    "smithsonian",
    "wikimedia-commons",
    "wikimedia-commons-depicts",
    "zq-own",
    "zq-search"
  )

  test("an import report of every provider, dry or stored, round trips through its codec"):
    for
      name <- providers
      variant <- Vector(commonsBy(name), storedBy(name))
    do assertEquals(readFromString[MediaImport.Report](writeToString(variant)), variant, name)

  test("a report's Markdown shows its mode, every licence with its verdict and every refusal and note"):
    Vector(commons, stored).foreach { report =>
      val text = MediaImport.markdown(report).shown
      val preview = report.dryRun == MediaImport.DryRun(literal = true)
      assert(text.linesIterator.next().endsWith(if preview then "(dry run — nothing stored)" else "(stored)"), text)
      assertEquals(text.contains("**Stored:**"), !preview, text)
      report.byLicence.foreach { tally =>
        val verdict = if tally.allowed == MediaImport.Flag(literal = true) then "yes" else "**no**"
        assert(text.contains(s"| `${tally.key.shown}` | ${tally.n.shown} | $verdict |"), text)
      }
      report.rejected.foreach(tally => assert(text.contains(s"- ${tally.key.shown}: ${tally.n.shown}"), text))
      (report.revoked ++ report.failed).foreach(note => assert(text.contains(s"- ${note.shown}"), text))
    }
    assert(
      MediaImport.markdown(stored).shown.contains("**Stored:** 2 new · 1 refreshed · 4 link(s) · 1 Commons category")
    )

  test("the Commons dry run keeps its report wording and refusal visibility"):
    val report = commons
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
    val report = new ImportReports(MediaAnswers(), ImportReports.Samples(3)).report(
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
