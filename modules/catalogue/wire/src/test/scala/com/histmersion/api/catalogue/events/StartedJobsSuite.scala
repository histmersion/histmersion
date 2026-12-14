package com.histmersion
package api.catalogue.events

import api.catalogue.places.PlacesOperations
import api.jobs.JobInfo
import api.kernel.operation.{Operation, Output}
import kernel.boundary.text.Show.shown

import munit.FunSuite
import sttp.tapir.DecodeResult

final class StartedJobsSuite extends FunSuite:
  private def check[I](operation: Operation[I, JobInfo]): Unit =
    val body =
      """{"id":"queued-job","kind":"site-types","status":"queued","citekey":null,"progress":null,"problems":null,"sha256":null,"createdAt":"2026-12-14T00:00:00Z","updatedAt":"2026-12-14T00:00:00Z","acquireItem":null,"detail":null}"""
    operation.exchange.output.read(Output.Reply.text(status = 202, body = body)) match
      case DecodeResult.Value(job) => assertEquals(job.id.shown, "queued-job")
      case other                   => fail(other.toString)
    operation.exchange.output.read(Output.Reply.text(status = 200, body = body)) match
      case DecodeResult.Mismatch(_, _) => ()
      case other                       => fail(other.toString)

  test("every catalogue job starter requires 202 and reads the shared job body"):
    check(EventsOperations.operation(EventsOperations.Import))
    check(EventsOperations.operation(EventsOperations.Rederive))
    check(EventsOperations.operation(EventsOperations.Candidates))
    check(PlacesOperations.operation(PlacesOperations.SiteTypesRefine))
