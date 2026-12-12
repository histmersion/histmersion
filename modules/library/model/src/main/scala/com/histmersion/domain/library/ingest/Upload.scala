package com.histmersion
package domain.library.ingest

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import java.util.Locale

import scala.collection.immutable.ArraySeq

final case class Upload(name: Upload.Name, bytes: Upload.Bytes)

object Upload:
  type Name = Name.T
  object Name extends Newtype[String, Pure]:
    def paper(extension: Extension): Name = carry(s"paper.${Extension.text(extension)}")

    extension (name: Name)
      def extension: Extension =
        val safe = unwrap(name).replace('\\', '/').split('/').lastOption.getOrElse("upload.bin")
        val suffix = safe.reverse.takeWhile(_ != '.').reverse
        Extension.of(
          if suffix.nonEmpty && suffix.length <= 8 && suffix.forall(_.isLetterOrDigit) then
            suffix.toLowerCase(Locale.ROOT)
          else "bin"
        )

  type Extension = Extension.T
  object Extension extends Newtype[String, Pure]:
    private[ingest] def of(text: String): Extension = carry(text)
    private[ingest] def text(extension: Extension): String = unwrap(extension)

  type Bytes = Bytes.T
  object Bytes extends Newtype[ArraySeq[Byte], Pure]:
    def copied(bytes: IArray[Byte]): Bytes = carry(ArraySeq.from(bytes))

    def vector(bytes: Bytes): Vector[Byte] = unwrap(bytes).toVector

    extension (bytes: Bytes) def size: Size = Size.of(unwrap(bytes).length.toLong)

  type Size = Size.T
  object Size extends Newtype[Long, Pure]:
    private[ingest] def of(size: Long): Size = carry(size)
    extension (size: Size)
      private[ingest] def empty: Boolean = unwrap(size) <= 0L
      private[ingest] def exceeds(limit: Size): Boolean = unwrap(size) > unwrap(limit)
