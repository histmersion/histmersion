package com.histmersion
package api.library.ingest

import api.kernel.operation.Command

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import munit.FunSuite
import sttp.model.Part
import sttp.tapir.DecodeResult

import scala.util.Try

final class IngestWireSuite extends FunSuite:
  test("the upload, offered as a form or as bytes, is a CLI command that sends its file as bytes"):
    val command = IngestOperations.command(IngestOperations.Upload)
    assertEquals(command.body, Command.Body.Binary)
    assert(command.parameters.exists(_.name == Command.Parameter.Name("author")))
    assertEquals(IngestOperations.command(IngestOperations.Reocr).body, Command.Body.Empty)

  test("an accepted upload retains its job, citekey, queued state and hash through JSON"):
    val json =
      """{"jobId":"019b7ca9-8c88-7c4d-9a63-379bbebeca03","citekey":"zqa_upload","status":"queued","sha256":"ba3491d4b4046fe30b2af74c6b29e8ba62e88d22f6a8304104ec4c0ab53ffd87"}"""
    val accepted = readFromString[Ingest.Accepted](json)
    assertEquals(readFromString[Ingest.Accepted](writeToString(accepted)), accepted)

  test("a local ingest decodes base64 with line breaks, refuses text that is not base64, and needs a citekey"):
    assertEquals(
      Ingest.Local.Base64.decoded(Ingest.Local.Base64("JVBE\nRi0x\r\nLjQ=")).map(Ingest.Bytes.array(_).toVector),
      Some("%PDF-1.4".getBytes("US-ASCII").toVector)
    )
    assertEquals(Ingest.Local.Base64.decoded(Ingest.Local.Base64("%%%")), None)
    val asked = readFromString[Ingest.Local]("""{"citekey":"zz_paper2026","path":"papers/zz.pdf","force":true}""")
    assertEquals(readFromString[Ingest.Local](writeToString(asked)), asked)
    assert(Try(readFromString[Ingest.Local]("""{"path":"papers/zz.pdf"}""")).isFailure)

  test("multipart conversion retains names and filenames and owns its immutable bytes"):
    val buffer = Ingest.Bytes.sent(Ingest.Bytes.of(Array[Byte](1, 2, 3)))
    val parts = Ingest.Part.received(Seq(Part("file", buffer).fileName("fixture.pdf"))) match
      case DecodeResult.Value(parts) => parts
      case failure                   => fail("multipart decoding failed: " + failure.toString)
    val _ = buffer.put(0, 9.toByte)
    val sent = Ingest.Part.sent(parts).head
    assertEquals(sent.name, "file")
    assertEquals(sent.fileName, Some("fixture.pdf"))
    assertEquals(Ingest.Part.received(Seq(sent)), DecodeResult.Value(parts))
    assertEquals(Ingest.Bytes.array(parts.head.bytes).toVector, Vector[Byte](1, 2, 3))

  test("binary decoding copies the remaining bytes without moving the buffer"):
    val buffer = Ingest.Bytes.sent(Ingest.Bytes.of(Array[Byte](0, 1, 2, 3, 4)))
    val _ = buffer.position(1)
    val _ = buffer.limit(4)
    val bytes = Ingest.Bytes.received(buffer.asReadOnlyBuffer())
    val _ = buffer.put(1, 9.toByte)
    assertEquals(Ingest.Bytes.array(bytes).toVector, Vector[Byte](1, 2, 3))
    assertEquals((buffer.position(), buffer.limit()), (1, 4))
    val sent = Ingest.Bytes.sent(bytes)
    val _ = sent.put(0, 8.toByte)
    assertEquals(Ingest.Bytes.array(bytes).toVector, Vector[Byte](1, 2, 3))

  test("multipart conversion preserves ordering and duplicate field names"):
    val parts = Vector(
      Ingest.Part(Ingest.Part.Name("force"), Ingest.Bytes.of(Array[Byte](1)), None),
      Ingest.Part(Ingest.Part.Name("file"), Ingest.Bytes.of(Array.emptyByteArray), Some(Ingest.Name("empty.pdf"))),
      Ingest.Part(Ingest.Part.Name("force"), Ingest.Bytes.of(Array[Byte](2)), None)
    )
    assertEquals(Ingest.Part.received(Ingest.Part.sent(parts)), DecodeResult.Value(parts))

  test("form text uses UTF-8 and replaces malformed byte sequences"):
    assertEquals(Ingest.Text.of(Ingest.Bytes.of(Array[Byte](-30, -126, -84))), Ingest.Text("€"))
    assertEquals(Ingest.Text.of(Ingest.Bytes.of(Array[Byte](-61, 40))), Ingest.Text("�("))

  test("multipart decoding rejects a body that was not read as a byte buffer"):
    assertEquals(
      Ingest.Part.received(Seq(Part("file", "unexpected text"))),
      DecodeResult.Mismatch("byte buffer", "file")
    )
