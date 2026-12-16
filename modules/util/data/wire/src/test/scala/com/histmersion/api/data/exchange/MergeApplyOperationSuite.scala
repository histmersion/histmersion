package com.histmersion
package api.data.exchange

import api.kernel.operation.{Command, Surfaces}

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonReaderException}
import munit.FunSuite

final class MergeApplyOperationSuite extends FunSuite:
  test("apply requests retain resolution inputs and reject unknown fields"):
    val request = readFromString[Merge.Apply.Request](
      """{"bundle":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa","planHash":"expected","resolutionFile":"resolve: {}\n","resolve":["S-one=keep-right"]}"""
    )
    assertEquals(readFromString[Merge.Apply.Request](writeToString(request)), request)
    assertEquals(request.resolve, Some(Vector(Merge.Resolution.Flag("S-one=keep-right"))))
    assertEquals(request.resolutionFile, Some(Merge.Resolution.Text("resolve: {}\n")))
    val _ = intercept[JsonReaderException](
      readFromString[Merge.Apply.Request]("""{"bundle":"x","planHash":"y","unexpected":true}""")
    )

  test("one apply operation declares REST, MCP, confirmation and dedicated CLI following"):
    assertEquals(MergeOperations.operation(MergeOperations.Apply).surfaces, Surfaces.All)
    assertEquals(MergeOperations.operation(MergeOperations.Applied).surfaces, Surfaces.All)
    val projection = MergeOperations.projection(MergeOperations.Apply).getOrElse(fail("apply projection"))
    assert(projection.confirmation.nonEmpty)
    val job = projection.job.getOrElse(fail("apply following"))
    assertEquals(job.command, MergeOperations.words(MergeOperations.Applied))
    assertEquals(job.id, Vector(Command.Parameter.Name("job")))
    assertEquals(job.state, Vector(Command.Parameter.Name("state")))
    assertEquals(job.pending, Vector(Command.Segment.Text("running")))
    assertEquals(job.done, Command.Segment.Text("done"))
    assertEquals(job.noWait, Command.Parameter.Name("no-wait"))

  test("all terminal apply states retain their recorded problem details"):
    Vector("done", "failed", "interrupted").foreach { state =>
      val text =
        s"""{"job":"one","state":"$state","bundle":"kept","planHash":"expected","elapsedMs":0,"result":null,"problems":[{"group":"merge","case":"PlanChanged","text":"the plan changed"}]}"""
      val result = readFromString[Merge.Apply](text)
      assertEquals(readFromString[Merge.Apply](writeToString(result)), result)
      assert(result.problems.nonEmpty)
    }
