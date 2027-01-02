package com.histmersion
package api.kernel.operation

import munit.FunSuite
import sttp.model.{Header, StatusCode}
import sttp.tapir.{header, query, stringBody}

final class OutputSuite extends FunSuite:
  private def binary: Operation[Unit, (Array[Byte], String, Option[String], String, StatusCode)] =
    Operation(
      id = Operation.Id("tile"),
      summary = Operation.Summary("a binary tile and its response fields"),
      surfaces = Surfaces.All,
      exchange = Exchange.get(
        Input.empty,
        Output.quintuple(
          Output.bytes,
          Output.header(header[String]("Content-Type")),
          Output.header(header[Option[String]]("Content-Encoding")),
          Output.header(header[String]("Cache-Control")),
          Output.status
        )
      )
    )

  test("binary replies preserve every byte, header value and status without casts") {
    val reply = Output.Reply(
      StatusCode.Ok,
      Vector(
        Header("content-type", "image/png"),
        Header("Content-Encoding", "gzip"),
        Header("Cache-Control", "public")
      ),
      Vector[Byte](0, 127, -128, -1)
    )
    Answer.of(binary, reply) match
      case Answer.Answered((bytes, mime, encoding, cache, status)) =>
        assertEquals(bytes.toVector, reply.body)
        assertEquals(mime, "image/png")
        assertEquals(encoding, Some("gzip"))
        assertEquals(cache, "public")
        assertEquals(status, StatusCode.Ok)
      case Answer.Refused(_) | Answer.Garbled => fail("the typed binary reply did not decode")
  }

  test("optional response headers may be absent and required ones may not") {
    val complete = Output.Reply(
      StatusCode.NoContent,
      Vector(Header("Content-Type", "image/webp"), Header("Cache-Control", "public")),
      Vector.empty
    )
    Answer.of(binary, complete) match
      case Answer.Answered((bytes, _, encoding, _, status)) =>
        assertEquals(bytes.toVector, Vector.empty)
        assertEquals(encoding, None)
        assertEquals(status, StatusCode.NoContent)
      case Answer.Refused(_) | Answer.Garbled => fail("an absent optional header was refused")
    val incomplete = Output.Reply(StatusCode.Ok, Vector(Header("Cache-Control", "public")), Vector.empty)
    assertEquals(Answer.of(binary, incomplete), Answer.Garbled)
  }

  test("string callers retain UTF-8 text through the transport envelope") {
    val operation = Operation(
      id = Operation.Id("text"),
      summary = Operation.Summary("Unicode text"),
      surfaces = Surfaces.All,
      exchange = Exchange.get(Input.empty, Output.body(stringBody))
    )
    assertEquals(Answer.of(operation, 200, "Όλυμπος 托罗斯"), Answer.Answered("Όλυμπος 托罗斯"))
  }

  test("a streamed output carries immutable metadata through output mappings and fixed fields") {
    val output = Output
      .body(stringBody)
      .streamed(name =>
        Output.Download(
          contentType = "application/octet-stream",
          disposition = s"attachment; filename=\"$name\"",
          Some(Output.Download.Bytes(3L))
        )
      )
      .map(name => Vector(name))(_.head)
      .precededBy(Output.empty)
      .followedBy(Output.empty)
    val metadata = output.download.getOrElse(fail("no download description"))(Vector("archive.dump"))
    assertEquals(metadata.contentType, "application/octet-stream")
    assertEquals(metadata.disposition, "attachment; filename=\"archive.dump\"")
    assertEquals(metadata.bytes, Some(Output.Download.Bytes(3L)))
    assertEquals(Output.empty.download, None)
  }

  test("six query components retain order and round-trip through their typed input") {
    val input = Input
      .sextuple(
        Input.query(query[Option[Int]]("a")),
        Input.query(query[Option[Int]]("b")),
        Input.query(query[Option[Int]]("c")),
        Input.query(query[Option[Int]]("d")),
        Input.query(query[Option[Int]]("e")),
        Input.query(query[Option[Int]]("f"))
      )
      .at("api", "geo")
    val operation = Operation(
      id = Operation.Id("geo"),
      summary = Operation.Summary("six filters"),
      surfaces = Surfaces.All,
      exchange = Exchange.get(input, Output.empty)
    )
    val filters = (Some(1), Some(2), None, Some(4), Some(5), Some(6))
    val written = input.write(filters)
    assertEquals(written.segments, Vector("api", "geo"))
    assertEquals(written.parameters, Vector("a" -> "1", "b" -> "2", "d" -> "4", "e" -> "5", "f" -> "6"))
    assertEquals(Asked(Vector.empty, written.parameters, written.body).input(operation), Some(filters))
  }
