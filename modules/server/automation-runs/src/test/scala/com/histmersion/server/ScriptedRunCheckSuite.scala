package com.histmersion
package server

import munit.FunSuite

import java.time.{Clock, Duration, Instant, ZoneId, ZoneOffset}
import java.util.concurrent.atomic.AtomicReference

import scala.io.Source

final class ScriptedRunCheckSuite extends FunSuite:
  private val start = Instant.parse("2027-01-02T05:32:53Z")

  test("the scripted run check passes when every reading of the clock is a lease's length later") {
    assertEquals(verdict(Ticking(start, Duration.ofSeconds(31L))), Right(ServerExit.Stopped))
  }

  test("the scripted run check passes on a clock that stands still") {
    assertEquals(verdict(Clock.fixed(start, ZoneOffset.UTC)), Right(ServerExit.Stopped))
  }

  private def verdict(clock: Clock) =
    val bundled = Bundled(
      reference = reference,
      index = "",
      built = None,
      commit = None,
      commitDate = None,
      loader = getClass.getClassLoader
    )
    RunCheckClients.open(bundled, Clock.fixed(start, ZoneOffset.UTC))((clients, spending) =>
      ScriptedRunCheck.replayed(reference, clock, clients, spending, RunsAnswers(), RunErrors.Wording.none)
    )

  private def reference: String =
    val source = Source.fromResource("reference.conf")
    try source.mkString
    finally source.close()

  final private class Ticking(start: Instant, step: Duration) extends Clock:
    private val ticks = AtomicReference(0L)
    def getZone: ZoneId = ZoneOffset.UTC
    override def withZone(zone: ZoneId): Clock = this
    def instant(): Instant = start.plus(step.multipliedBy(ticks.updateAndGet(_ + 1L)))
