package com.histmersion.server

import com.histmersion.api.jobs.{InitPlan, JobDetail, JobInfo, JobsOperations}
import com.histmersion.kernel.boundary.text.Show.shown
import com.histmersion.util.jobs.Job
import hearth.kindlings.optics.syntax.*
import java.nio.charset.StandardCharsets.UTF_8
import munit.FunSuite

final class BasemapJobKindsOracleSuite extends FunSuite:
  private def empty: JobDetail = JobDetail(
    about = None,
    basemap = None,
    eventImport = None,
    eventRederive = None,
    events = None,
    init = None,
    media = None,
    planHash = None,
    recheck = None,
    skippedPeriodCount = JobDetail.SkippedCount(0),
    skippedPeriods = Vector.empty,
    vacuum = None
  )

  private def details: Vector[(String, JobDetail)] = Vector(
    "none" -> empty,
    "init" -> empty.modify(_.init).setTo(Some(InitPlan(
      gazetteer = InitPlan.Gazetteer(true),
      periodPresets = InitPlan.Presets(true),
      fetch = Vector(InitPlan.Fetch("land")),
      check = InitPlan.Check(false)
    ))),
    "plan" -> empty.modify(_.planHash).setTo(Some(JobDetail.Raw("abc123"))),
    "vacuum" -> empty.modify(_.vacuum).setTo(Some(JobDetail.Raw("""{"analyze":true,"tables":["sources","places"]}"""))),
    "media" -> empty.modify(_.media).setTo(Some(JobDetail.Raw("pictures of 3 places"))),
    "events" -> empty.modify(_.events).setTo(Some(JobDetail.Raw("gvp: 10 parts"))),
    "about" -> empty.modify(_.about).setTo(Some(JobDetail.About("the vector map of crete"))),
    "recheck" -> empty.modify(_.recheck).setTo(Some(JobDetail.Raw(
      """{"all":true,"upTo":7,"since":"2026-10-01","by":"","resumes":null}"""
    )))
  )

  private def job(detail: Option[JobDetail], citekey: Option[JobInfo.Citekey]): JobInfo = JobInfo(
    id = JobInfo.Id("j"),
    kind = JobInfo.Kind.BasemapFetch,
    status = JobInfo.Status.Done,
    citekey = citekey,
    progress = None,
    problems = None,
    sha256 = None,
    createdAt = JobInfo.CreatedAt("1970-01-01T00:00:00Z"),
    updatedAt = JobInfo.UpdatedAt("1970-01-01T00:00:00Z"),
    acquireItem = None,
    detail = detail
  )

  private def subject(record: JobInfo): String =
    JobsOperations.markdown(JobsOperations.Show, record.id, record).shown.linesIterator
      .find(_.startsWith("subject: "))
      .map(_.stripPrefix("subject: "))
      .getOrElse("-")

  private def original: Vector[String] =
    val input = getClass.getResourceAsStream("/oracle/basemap/master-job-kinds.txt")
    val lines = try String(input.readAllBytes(), UTF_8).linesIterator.toVector
    finally input.close()
    val section = lines.dropWhile(!_.startsWith("basemap-fetch\t"))
    assert(section.nonEmpty)
    section.take(1) ++ section.drop(1).takeWhile(_.startsWith("  "))

  test("the registered basemap kind and every displayed subject match the original record"):
    val composition = TestComposition("histmersion { server { port = 8000 } }", Vector.empty, TestComposition.owner).composition
    val entry = composition.jobKinds.entries.find(_.kind == Job.Kind("basemap-fetch")).getOrElse(fail("no basemap kind"))
    val stoppable = entry.stoppable == Job.Kinds.Stoppable.Yes
    val header = s"${entry.kind.shown}\t${entry.name.shown}\tstoppable=$stoppable"
    val rows = details.map((name, detail) => s"  $name\t${subject(job(detail = Some(detail), citekey = None))}")
    val cited = s"  citekey\t${subject(job(detail = None, citekey = Some(JobInfo.Citekey("hattusa_1990"))))}"
    assertNoDiff((Vector(header) ++ rows :+ cited).mkString("", "\n", "\n"), original.mkString("", "\n", "\n"))
