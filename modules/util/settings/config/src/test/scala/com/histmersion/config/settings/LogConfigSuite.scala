package com.histmersion
package config.settings

import util.log.{Recording, Retention}
import util.log.LogService.Event
import util.storage.Root

import munit.FunSuite

final class LogConfigSuite extends FunSuite:
  private def bundled: String =
    val stream = getClass.getClassLoader.getResourceAsStream("reference.conf")
    try String(stream.readAllBytes(), "UTF-8")
    finally stream.close()

  private def read(environment: Map[String, String]): Either[String, Recording] =
    Layers
      .of(bundled, Layers.UserFile.none, environment)
      .left
      .map(_.toString)
      .flatMap(layers => LogConfig.settings(layers.resolved).left.map(_.toString))
      .map(_.recording(Root("/data/logs/structured")))

  test("the bundled log keeps master's retention and writer settings; no dir means the data dir's"):
    val recording = read(Map.empty)
    assertEquals(
      recording.map(_.retention),
      Right(
        Retention(ordinary = Retention.Days(30), problems = Retention.Days(90), largest = Retention.Bytes(1073741824L))
      )
    )
    assertEquals(recording.map(_.dir), Right(Root("/data/logs/structured")))
    assertEquals(recording.map(_.queue), Right(Recording.Queue(20000)))
    assertEquals(recording.map(_.batch), Right(Recording.Batch(500)))
    assertEquals(recording.map(_.flush.period.toMillis), Right(200L))
    assertEquals(recording.map(_.backlog), Right(Recording.Backlog(100000)))
    assertEquals(recording.map(_.pruneEvery), Right(Retention.Minutes(60)))
    assertEquals(
      recording.map(_.treatment(Event.Method("GET"), Recording.Path("/api/tiles/1/2/3"))),
      Right(Recording.Treatment.Counted)
    )

  test("the environment names the dir and the days"):
    val recording = read(Map("HISTMERSION_LOG_DIR" -> "/elsewhere", "HISTMERSION_LOG_KEEP_DAYS" -> "7"))
    assertEquals(recording.map(_.dir), Right(Root("/elsewhere")))
    assertEquals(recording.map(_.retention.ordinary), Right(Retention.Days(7)))
