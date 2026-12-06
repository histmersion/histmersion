package com.histmersion.api.library.ingest

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import munit.FunSuite
import sttp.model.Part

final class IngestWireSuite extends FunSuite:
  test("an accepted upload retains its job, citekey, queued state and hash through JSON"):
    val json =
      """{"jobId":"019b7ca9-8c88-7c4d-9a63-379bbebeca03","citekey":"zqa_upload","status":"queued","sha256":"ba3491d4b4046fe30b2af74c6b29e8ba62e88d22f6a8304104ec4c0ab53ffd87"}"""
    val accepted = readFromString[Ingest.Accepted](json)
    assertEquals(readFromString[Ingest.Accepted](writeToString(accepted)), accepted)

  test("multipart conversion retains names and filenames and owns its immutable bytes"):
    val bytes = Array[Byte](1, 2, 3)
    val parts = Ingest.Part.received(Seq(Part("file", bytes).fileName("fixture.pdf")))
    bytes(0) = 9
    val sent = Ingest.Part.sent(parts).head
    assertEquals(sent.name, "file")
    assertEquals(sent.fileName, Some("fixture.pdf"))
    assertEquals(sent.body.toVector, Vector[Byte](1, 2, 3))
