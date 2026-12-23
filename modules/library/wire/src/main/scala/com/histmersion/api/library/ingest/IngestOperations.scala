package com.histmersion
package api.library.ingest

import api.kernel.Markdown
import api.kernel.operation.{
  Catalogue,
  Command,
  Exchange,
  Input,
  Operation,
  Output,
  Permission,
  Projection,
  Rationale,
  Rendered,
  Requires,
  Surface,
  Surfaces
}
import api.kernel.time.Year
import api.library.Citekey
import api.library.sources.Source
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.text.Show.shown
import util.nonempty.NonEmptyVector

import sttp.model.{ContentTypeRange, HeaderNames, StatusCode}
import sttp.tapir.{
  byteBufferBody,
  header,
  multipartBody,
  path,
  query,
  statusCode,
  Codec,
  CodecFormat,
  MultipartCodec,
  RawBodyType,
  RawPart,
  Schema
}

sealed trait IngestOperations[I, O]

object IngestOperations extends Catalogue[IngestOperations], Rendered[IngestOperations]:
  case object Local extends IngestOperations[Ingest.Local, Ingest.Accepted] with Requires[Permission.LibraryWrite]

  case object Upload
      extends IngestOperations[
        (
            (
                Option[Citekey],
                Option[Ingest.Name],
                Option[Ingest.Quality],
                Option[Ingest.Force],
                Option[Ingest.Item],
                Vector[Ingest.Part]
            ),
            Ingest.Described
        ),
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
    Vector(uploaded, declare(Local), original, declare(Reocr))

  override def words[I, O](declared: IngestOperations[I, O]): Vector[Command.Word] = declared match
    case Local    => Vector(Command.Word("ingest"), Command.Word("local"))
    case Upload   => Vector(Command.Word("ingest"), Command.Word("file"))
    case Reocr    => Vector(Command.Word("reocr"))
    case Original => Command.Word.of(operation(declared).id)

  override def projection[I, O](declared: IngestOperations[I, O]): Option[Projection] = declared match
    case Upload =>
      Some(
        Projection(
          argument = Some(Command.Parameter.Name("file")),
          switches = Vector(Command.Parameter.Name("quality"), Command.Parameter.Name("force")),
          confirmation = None,
          job = None
        )
      )
    case Reocr =>
      Some(Projection(switches = Vector(Command.Parameter.Name("quality")), confirmation = None, job = None))
    case Local | Original => None

  override def guidance[I, O](declared: IngestOperations[I, O]): Option[Operation.Guidance] = declared match
    case Local =>
      Some(
        Operation.Guidance(
          "OCR a PDF/EPUB into a source and keep its figures. Give EITHER `path` (a file inside the server's " +
            "corpus.dir; refused when that setting is empty or the path leaves the folder) OR `base64` (the document " +
            "itself, for smaller files), plus a `citekey`. This answers at once with a job id, because converting a " +
            "long scan takes minutes: follow it with `job_status`. `quality` runs the slow, accurate OCR (use it for " +
            "image-only scans). `force` accepts a file already stored under another " +
            "citekey; when the citekey exists only its body and figures are replaced. `acquireItem` names the " +
            "acquisition item the document fulfils. `filename` names the document when the path or bytes do not. " +
            "`title`, `authors`, `year`, `doi` and `provenance` describe the source once its text is stored."
        )
      )
    case Upload | Reocr | Original => None

  def markdown[I, O](declared: IngestOperations[I, O], asked: I, answer: O): Markdown = declared match
    case Local    => Ingest.Accepted.markdown(answer)
    case Upload   => Ingest.Accepted.markdown(answer)
    case Reocr    => Ingest.Accepted.markdown(answer)
    case Original =>
      Markdown.lines(Vector(s"The stored original of `${asked.shown}` (${answer._3.shown})."))

  private def rest: Surfaces = Surfaces.Only(
    NonEmptyVector.one(Surface.Rest),
    Rationale("the document travels as a binary upload or download over HTTP")
  )

  private def sent: Surfaces = Surfaces.Only(
    NonEmptyVector.of(Surface.Rest, Surface.Cli),
    Rationale(
      "the CLI sends a file of the person's machine; an agent sends a corpus path or base64 through ingest, " +
        "and master offered re-OCR on the CLI only"
    )
  )

  private def described: Input[Ingest.Described] =
    Input
      .quintuple(
        Input.query(query[Option[Source.Title]]("title")),
        Input.query(query[List[Source.Author]]("author")),
        Input.query(query[Option[Year]]("year")),
        Input.query(query[Option[Source.Doi]]("doi")),
        Input.query(query[Option[Source.Provenance]]("provenance"))
      )
      .map((title, authors, year, doi, provenance) => Ingest.Described(title, authors.toVector, year, doi, provenance))(
        described => (described.title, described.authors.toList, described.year, described.doi, described.provenance)
      )

  private def multipart: MultipartCodec[Vector[Ingest.Part]] = MultipartCodec(
    RawBodyType.MultipartBody(Map.empty, Some(RawBodyType.ByteBufferBody)),
    Codec
      .id[Seq[RawPart], CodecFormat.MultipartFormData](CodecFormat.MultipartFormData(), Schema.binary)
      .mapDecode(Ingest.Part.received)(Ingest.Part.sent)
  )

  def operation[I, O](declared: IngestOperations[I, O]): Operation[I, O] = declared match
    case Local =>
      Operation(
        id = Operation.Id("ingest"),
        summary = Operation.Summary(
          "queue the OCR of a document the server reads from its corpus folder, or of one sent in the call as base64"
        ),
        surfaces = Surfaces.Only(
          NonEmptyVector.of(Surface.Rest, Surface.Mcp),
          Rationale(
            "the CLI uploads the file itself through ingest_upload (ingest file); an agent names a file or sends it " +
              "inline"
          )
        ),
        exchange = Exchange.post(
          Input.body(Operation.json[Ingest.Local]).at("api", "ingest", "local"),
          Output
            .body(Operation.json[Ingest.Accepted])
            .precededBy(Output.fixedStatus(statusCode(StatusCode.Accepted)))
        )
      )
    case Upload =>
      Operation(
        id = Operation.Id("ingest_upload"),
        summary = Operation.Summary(
          "store a local PDF or EPUB as a source's original and queue its OCR; title, author, year, doi and " +
            "provenance describe the source it becomes"
        ),
        surfaces = sent,
        exchange = Exchange.post(
          Input.pair(
            Input
              .sextuple(
                Input.query(query[Option[Citekey]]("citekey")),
                Input.query(query[Option[Ingest.Name]]("filename")),
                Input.query(query[Option[Ingest.Quality]]("quality")),
                Input.query(query[Option[Ingest.Force]]("force")),
                Input.query(query[Option[Ingest.Item]]("acquireItem")),
                Input.oneOfBody(
                  ContentTypeRange.exactNoCharset(multipart.codec.format.mediaType) -> Input.multipart(
                    multipartBody(using multipart)
                      .description(
                        "Form parts: file (the bytes and filename), citekey, quality, force and acquireItem."
                      )
                  ),
                  ContentTypeRange.AnyRange -> Input.binary(
                    byteBufferBody.map(bytes =>
                      Vector(Ingest.Part(Ingest.Part.Name("file"), Ingest.Bytes.received(bytes), None))
                    )(parts =>
                      Ingest.Bytes
                        .sent(parts.find(_.name == Ingest.Part.Name("file")).fold(Ingest.Bytes.empty)(_.bytes))
                    )
                  )
                )
              )
              .at("api", "ingest"),
            described
          ),
          Output
            .body(Operation.json[Ingest.Accepted])
            .precededBy(Output.fixedStatus(statusCode(StatusCode.Accepted)))
        )
      )
    case Reocr =>
      Operation(
        id = Operation.Id("reocr_source"),
        summary = Operation.Summary("queue OCR of a stored original; quality runs the slow, accurate OCR"),
        surfaces = sent,
        exchange = Exchange.post(
          Input.pair(
            Input.capture(path[Citekey]("citekey")).at("api", "sources").followedBy("reocr"),
            Input.query(query[Option[Ingest.Quality]]("quality"))
          ),
          Output
            .body(Operation.json[Ingest.Accepted])
            .precededBy(Output.fixedStatus(statusCode(StatusCode.Accepted)))
        )
      )
    case Original =>
      Operation(
        id = Operation.Id("get_original"),
        summary = Operation.Summary("download a source's stored original"),
        surfaces = rest,
        exchange = Exchange.get(
          Input.capture(path[Citekey]("citekey")).at("api", "sources").followedBy("original"),
          Output
            .triple(
              Output.binary(byteBufferBody.map(Ingest.Bytes.received)(Ingest.Bytes.sent)),
              Output.header(header[Ingest.Disposition](HeaderNames.ContentDisposition)),
              Output.header(header[Ingest.MediaType](HeaderNames.ContentType))
            )
            .followedBy(Output.fixedHeader(header("X-Content-Type-Options", "nosniff")))
        )
      )
