package com.histmersion.api.library.ingest

import com.histmersion.api.kernel.operation.{Catalogue, Operation, Permission, Rationale, Requires, Surface, Surfaces}
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import com.histmersion.api.library.Citekey
import com.histmersion.util.nonempty.NonEmptyVector
import sttp.model.{ContentTypeRange, HeaderNames, StatusCode}
import sttp.tapir.{byteArrayBody, header, multipartBody, oneOfBody, path, query, statusCode, stringToPath}

sealed trait IngestOperations[I, O]

object IngestOperations extends Catalogue[IngestOperations]:
  case object Upload
      extends IngestOperations[
        (Option[Citekey], Option[Ingest.Name], Option[Ingest.Force], Option[Ingest.Item], Vector[Ingest.Part]),
        Ingest.Accepted
      ]
      with Requires[Permission.LibraryWrite]

  case object Reocr
      extends IngestOperations[(Citekey, Option[Ingest.Quality]), Ingest.Accepted]
      with Requires[Permission.LibraryWrite]

  case object Original
      extends IngestOperations[Citekey, (Ingest.Bytes, Ingest.Disposition, Ingest.MediaType)]
      with Requires[Permission.LibraryRead]

  def operations: Vector[Catalogue.Declared[IngestOperations, ?, ?]] =
    val uploaded: Catalogue.Declared[IngestOperations, ?, ?] = declare(Upload)
    val original: Catalogue.Declared[IngestOperations, ?, ?] = declare(Original)
    Vector(uploaded, original, declare(Reocr))

  private def rest: Surfaces = Surfaces.Only(
    NonEmptyVector.one(Surface.Rest),
    Rationale("the document travels as a binary upload or download over HTTP")
  )

  def operation[I, O](declared: IngestOperations[I, O]): Operation[I, O] = declared match
    case Upload =>
      Operation(
        id = Operation.Id("ingest_upload"),
        summary = Operation.Summary("store an original and queue its OCR"),
        surfaces = rest,
        endpoint = Operation.answering.post
          .in("api" / "ingest")
          .in(query[Option[Citekey]]("citekey"))
          .in(query[Option[Ingest.Name]]("filename"))
          .in(query[Option[Ingest.Force]]("force"))
          .in(query[Option[Ingest.Item]]("acquireItem"))
          .in(
            oneOfBody(
              ContentTypeRange.exactNoCharset(multipartBody.codec.format.mediaType) -> multipartBody
                .map(
                  Ingest.Part.received
                )(Ingest.Part.sent)
                .description("Form parts: file (the bytes and filename), citekey, force and acquireItem."),
              ContentTypeRange.AnyRange -> byteArrayBody.map(bytes =>
                Vector(Ingest.Part(Ingest.Part.Name("file"), Ingest.Bytes.of(bytes), None))
              )(parts =>
                parts
                  .find(_.name == Ingest.Part.Name("file"))
                  .fold(Array.emptyByteArray)(part => Ingest.Bytes.array(part.bytes))
              )
            )
          )
          .out(statusCode(StatusCode.Accepted))
          .out(Operation.json[Ingest.Accepted])
      )
    case Reocr =>
      Operation(
        id = Operation.Id("reocr_source"),
        summary = Operation.Summary("queue OCR of a stored original"),
        surfaces = rest,
        endpoint = Operation.answering.post
          .in("api" / "sources" / path[Citekey]("citekey") / "reocr")
          .in(query[Option[Ingest.Quality]]("quality"))
          .out(statusCode(StatusCode.Accepted))
          .out(Operation.json[Ingest.Accepted])
      )
    case Original =>
      Operation(
        id = Operation.Id("get_original"),
        summary = Operation.Summary("download a source's stored original"),
        surfaces = rest,
        endpoint = Operation.answering.get
          .in("api" / "sources" / path[Citekey]("citekey") / "original")
          .out(byteArrayBody.map(Ingest.Bytes.of)(Ingest.Bytes.array))
          .out(header[Ingest.Disposition](HeaderNames.ContentDisposition))
          .out(header[Ingest.MediaType](HeaderNames.ContentType))
          .out(header("X-Content-Type-Options", "nosniff"))
      )
