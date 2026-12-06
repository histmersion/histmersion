package com.histmersion.domain.library.ingest

import com.histmersion.kernel.boundary.converter.Conversion
import com.histmersion.util.http.{Client, HttpProblem, Status, Url}
import com.histmersion.util.jobs.Job
import com.histmersion.util.nonempty.NonEmptyVector
import munit.FunSuite

final class WorkerErrorsSuite extends FunSuite:
  test("structured converter refusals keep the address, status and response details"):
    val problem = Conversion.Problem.Refused(
      Url("http://converter.test/convert"),
      Status(422),
      Conversion.Detail("conversion failed: unreadable document")
    )
    val error = WorkerErrors.of(NonEmptyVector.one(problem)).head
    assertEquals(error.group, Job.Error.Group("Converter"))
    assertEquals(error.code, Job.Error.Code("Refused"))
    assert(error.data.toString.contains("http://converter.test/convert"))
    assert(error.data.toString.contains("422"))
    assert(error.data.toString.contains("unreadable document"))

  test("a timeout keeps the allowed budget and the settings hint"):
    val problem = HttpProblem.TimedOut(Url("http://converter.test/convert"), Client.Seconds(2325L))
    val error = WorkerErrors.of(NonEmptyVector.one(problem)).head
    assertEquals(error.code, Job.Error.Code("TimedOut"))
    assert(error.data.toString.contains("2325"))
    assert(error.data.toString.contains("converter.seconds-per-page"))
