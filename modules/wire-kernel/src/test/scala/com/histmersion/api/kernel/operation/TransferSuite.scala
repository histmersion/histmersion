package com.histmersion.api.kernel.operation

import java.nio.ByteBuffer
import munit.FunSuite
import scala.reflect.Typeable
import sttp.model.{ContentTypeRange, Header, Part, StatusCode}
import sttp.tapir.{
  byteBufferBody,
  header,
  multipartBody,
  statusCode,
  Codec,
  CodecFormat,
  DecodeResult,
  MultipartCodec,
  RawBodyType,
  RawPart,
  Schema
}

final class TransferSuite extends FunSuite:
  private def bytes(buffer: ByteBuffer): Vector[Byte] =
    Vector.tabulate(buffer.remaining())(index => buffer.get(buffer.position() + index))

  private def multipart: MultipartCodec[Vector[Byte]] = MultipartCodec(
    RawBodyType.MultipartBody(Map.empty, Some(RawBodyType.ByteBufferBody)),
    Codec
      .id[Seq[RawPart], CodecFormat.MultipartFormData](CodecFormat.MultipartFormData(), Schema.binary)
      .mapDecode(parts =>
        parts.headOption.flatMap(part => summon[Typeable[ByteBuffer]].unapply(part.body)) match
          case Some(buffer) => DecodeResult.Value(bytes(buffer))
          case _            => DecodeResult.Missing
      )(value => Vector(Part("file", ByteBuffer.wrap(value.toArray))))
  )

  private def transfer: Operation[Vector[Byte], Vector[Byte]] =
    Operation(
      id = Operation.Id("transfer"),
      summary = Operation.Summary("a document transfer"),
      surfaces = Surfaces.All,
      exchange = Exchange.put(
        Input
          .oneOfBody(
            ContentTypeRange.exactNoCharset(multipart.codec.format.mediaType) -> Input.multipart(
              multipartBody(using multipart)
            ),
            ContentTypeRange.AnyRange -> Input.binary(
              byteBufferBody.map(bytes)(value => ByteBuffer.wrap(value.toArray))
            )
          )
          .at("api", "transfer"),
        Output
          .binary(byteBufferBody.map(bytes)(value => ByteBuffer.wrap(value.toArray)))
          .precededBy(Output.fixedStatus(statusCode(StatusCode.Accepted)))
          .followedBy(Output.fixedHeader(header("X-Content-Type-Options", "nosniff")))
      )
    )

  test("binary and multipart requests decode through their own typed codec") {
    val value = Vector[Byte](0, 127, -128, -1)
    val binary = Asked(Vector.empty, Vector.empty, None, Some(Input.Entity.Binary(value)))
    assertEquals(binary.input(transfer), Some(value))
    val written = transfer.exchange.input.write(value)
    assertEquals(written.segments, Vector("api", "transfer"))
    assertEquals(Asked(Vector.empty, written.parameters, written.body, written.entity).input(transfer), Some(value))
    assertEquals(Asked(Vector.empty, Vector.empty, None).input(transfer), None)
    val malformed = Asked(Vector.empty, Vector.empty, None, Some(Input.Entity.Multipart(Vector(Part("file", "text")))))
    assertEquals(malformed.input(transfer), None)
  }

  test("fixed output fields are checked without becoming tuple components") {
    val value = Vector[Byte](0, -1, 42)
    val headers = Vector(Header("x-content-type-options", "nosniff"))
    assertEquals(Answer.of(transfer, Output.Reply(StatusCode.Accepted, headers, value)), Answer.Answered(value))
    assertEquals(Answer.of(transfer, Output.Reply(StatusCode.Ok, headers, value)), Answer.Garbled)
    assertEquals(Answer.of(transfer, Output.Reply(StatusCode.Accepted, Vector.empty, value)), Answer.Garbled)
  }
