package com.histmersion
package domain.media.assets

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import java.nio.ByteBuffer
import java.security.MessageDigest

import scala.collection.immutable.ArraySeq

type Bytes = Bytes.T

object Bytes extends Newtype[ArraySeq[Byte], Pure]:
  def from(bytes: Vector[Byte]): Bytes = carry(ArraySeq.from(bytes))
  def of(content: ArraySeq[Byte]): Bytes = carry(content)
  def vector(bytes: Bytes): Vector[Byte] = unwrap(bytes).toVector
  def content(bytes: Bytes): ArraySeq[Byte] = unwrap(bytes)
  def size(bytes: Bytes): Size = Size.of(unwrap(bytes).length.toLong)
  def sha256(bytes: Bytes): Digest =
    val digest = MessageDigest.getInstance("SHA-256")
    val content = ByteBuffer.allocate(unwrap(bytes).length)
    unwrap(bytes).foreach { byte =>
      val _ = content.put(byte)
    }
    val _ = content.flip()
    digest.update(content)
    Digest.of(digest.digest().map(b => f"${b & 0xff}%02x").mkString)
  private[media] def admitted(bytes: Bytes, limit: Limit): Boolean =
    unwrap(bytes).nonEmpty && unwrap(bytes).length.toLong <= Limit.long(limit)
  private[media] def exceeds(bytes: Bytes, limit: Limit): Boolean = unwrap(bytes).length.toLong > Limit.long(limit)

  type Limit = Limit.T
  object Limit extends Newtype[Long, Pure]:
    private[assets] def long(limit: Limit): Long = unwrap(limit)

  type Size = Size.T
  object Size extends Newtype[Long, Pure]:
    private[assets] def of(length: Long): Size = carry(length)

  type Digest = Digest.T
  object Digest extends Newtype[String, Pure]:
    private[assets] def of(text: String): Digest = carry(text)
    private[media] def text(digest: Digest): String = unwrap(digest)
