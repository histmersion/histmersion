package com.histmersion
package api.samples.jobs

import api.jobs.{JobInfo, JobPage}
import api.kernel.problem.Problem
import api.samples.WireSample
import util.nonempty.NonEmptyVector

object JobsSamples:
  def running: JobInfo =
    JobInfo(
      id = JobInfo.Id("0b9e6c1a-5d4f-4e2a-8c7b-1a2b3c4d5e6f"),
      kind = JobInfo.Kind("ingest"),
      status = JobInfo.Status.Running,
      citekey = Some(JobInfo.Citekey("smith2020")),
      progress = Some(JobInfo.Progress("page 12 of 40")),
      problems = None,
      sha256 = None,
      createdAt = JobInfo.CreatedAt("2026-12-20T12:00:00Z"),
      updatedAt = JobInfo.UpdatedAt("2026-12-20T12:20:00Z"),
      acquireItem = Some(JobInfo.AcquireItem("7")),
      detail = None
    )

  def failed: JobInfo =
    JobInfo(
      id = JobInfo.Id("1c0f7d2b-6e5a-4f3b-9d8c-2b3c4d5e6f70"),
      kind = JobInfo.Kind.EventsImport,
      status = JobInfo.Status.Failed,
      citekey = None,
      progress = None,
      problems = Some(
        NonEmptyVector.one(
          Problem(Problem.Group("upstream"), Problem.Case("unreachable"), Problem.Text("The catalogue did not answer."))
        )
      ),
      sha256 = None,
      createdAt = JobInfo.CreatedAt("2026-12-19T08:00:00Z"),
      updatedAt = JobInfo.UpdatedAt("2026-12-19T08:00:00Z"),
      acquireItem = None,
      detail = None
    )

  def page: JobPage =
    JobPage(
      jobs = Vector(running, failed),
      next = Some(JobPage.Cursor("older")),
      kinds = Vector(
        JobPage.KindCount(JobInfo.Kind("ingest"), JobPage.Count(1)),
        JobPage.KindCount(JobInfo.Kind.EventsImport, JobPage.Count(1))
      )
    )

  def exported: Vector[WireSample] = Vector(WireSample.of(WireSample.File("jobs/page"), page))
