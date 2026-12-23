package com.histmersion
package api.library.ingest

import api.kernel.Markdown
import api.kernel.time.Year
import api.library.Citekey
import api.library.sources.Source
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given
import kernel.boundary.text.Show.shown

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure
import sttp.model.Part as Multipart
import sttp.tapir.{DecodeResult, RawPart}

import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets.UTF_8
import java.util.{Base64 as JavaBase64, UUID}

import scala.collection.immutable.ArraySeq
import scala.reflect.Typeable

object Ingest:
  type Bytes = Bytes.T
  object Bytes extends Newtype[ArraySeq[Byte], Pure]:
    def empty: Bytes = carry(ArraySeq.empty)
    def of(bytes: Array[Byte]): Bytes = carry(ArraySeq.unsafeWrapArray(bytes.clone()))
    def array(bytes: Bytes): Array[Byte] = unwrap(bytes).toArray
    def received(buffer: ByteBuffer): Bytes =
      carry(ArraySeq.tabulate(buffer.remaining())(index => buffer.get(buffer.position() + index)))
    def sent(bytes: Bytes): ByteBuffer =
      val buffer = ByteBuffer.allocate(unwrap(bytes).size)
      unwrap(bytes).foreach { byte =>
        val _ = buffer.put(byte)
      }
      buffer.flip()

  type Text = Text.T
  object Text extends Newtype[String, Pure]:
    def of(bytes: Bytes): Text = carry(UTF_8.decode(Bytes.sent(bytes)).toString)

  final case class Part(name: Part.Name, bytes: Bytes, filename: Option[Ingest.Name])

  object Part:
    type Name = Name.T
    object Name extends Newtype[String, Pure]:
      private[ingest] def of(text: String): Name = carry(text)
      private[ingest] def text(name: Name): String = unwrap(name)

    def received(parts: Seq[RawPart]): DecodeResult[Vector[Part]] =
      DecodeResult
        .sequence(parts.map { part =>
          summon[Typeable[ByteBuffer]].unapply(part.body) match
            case Some(buffer) =>
              DecodeResult.Value(Part(Name.of(part.name), Bytes.received(buffer), part.fileName.map(Ingest.Name.of)))
            case _ => DecodeResult.Mismatch("byte buffer", part.name)
        })
        .map(_.toVector)

    def sent(parts: Vector[Part]): Seq[RawPart] =
      parts.map { part =>
        val raw = Multipart(Name.text(part.name), Bytes.sent(part.bytes))
        part.filename.fold(raw)(name => raw.fileName(Ingest.Name.text(name)))
      }

  type Name = Name.T
  object Name extends Newtype[String, Pure]:
    private[ingest] def of(text: String): Name = carry(text)
    private[ingest] def text(name: Name): String = unwrap(name)
  type Quality = Quality.T
  object Quality extends Newtype[Boolean, Pure]
  type Force = Force.T
  object Force extends Newtype[Boolean, Pure]
  type Item = Item.T
  object Item extends Newtype[Int, Pure]
  type JobId = JobId.T
  object JobId extends Newtype[UUID, Pure]
  type Sha256 = Sha256.T
  object Sha256 extends Newtype[String, Pure]
  type Status = Status.T
  object Status extends Newtype[String, Pure]
  type Disposition = Disposition.T
  object Disposition extends Newtype[String, Pure]
  type MediaType = MediaType.T
  object MediaType extends Newtype[String, Pure]:
    def forExtension(extension: Name): MediaType =
      val suffix: MediaType = lift.carried(extension)
      unwrap(suffix) match
        case "pdf"          => MediaType("application/pdf")
        case "epub"         => MediaType("application/epub+zip")
        case "txt"          => MediaType("text/plain")
        case "md"           => MediaType("text/markdown")
        case "html" | "htm" => MediaType("text/html")
        case _              => MediaType("application/octet-stream")

  final case class Accepted(jobId: JobId, citekey: Citekey, status: Status, sha256: Option[Sha256])
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  object Accepted:
    def markdown(accepted: Accepted): Markdown =
      Markdown.lines(
        Vector(
          s"Queued the OCR of `${accepted.citekey.shown}` as job `${accepted.jobId.shown}`" +
            accepted.sha256.fold("")(digest => s" (sha256 ${digest.shown.take(12)}…)") +
            ". Follow it with `job_status` until it is done or failed."
        )
      )

  final case class Local(
      citekey: Citekey,
      path: Option[Local.Path],
      base64: Option[Local.Base64],
      filename: Option[Name],
      quality: Option[Quality],
      force: Option[Force],
      acquireItem: Option[Item],
      title: Option[Source.Title],
      authors: Option[Vector[Source.Author]],
      year: Option[Year],
      doi: Option[Source.Doi],
      provenance: Option[Source.Provenance]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Described(
      title: Option[Source.Title],
      authors: Vector[Source.Author],
      year: Option[Year],
      doi: Option[Source.Doi],
      provenance: Option[Source.Provenance]
  )

  object Described:
    def of(local: Local): Described =
      Described(local.title, local.authors.getOrElse(Vector.empty), local.year, local.doi, local.provenance)

  object Local:
    type Path = Path.T
    object Path extends Newtype[String, Pure]

    type Base64 = Base64.T
    object Base64 extends Newtype[String, Pure]:
      def decoded(value: Base64): Option[Bytes] =
        try Some(Bytes.of(JavaBase64.getDecoder.decode(unwrap(value).filterNot(_.isWhitespace))))
        catch case _: IllegalArgumentException => None
