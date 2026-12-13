package com.histmersion
package api.media.assets

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import java.nio.ByteBuffer

import scala.collection.immutable.ArraySeq

object Blob:
  type Bytes = Bytes.T
  object Bytes extends Newtype[ArraySeq[Byte], Pure]:
    def received(buffer: ByteBuffer): Bytes =
      carry(ArraySeq.tabulate(buffer.remaining())(index => buffer.get(buffer.position() + index)))

    def sent(bytes: Bytes): ByteBuffer =
      val buffer = ByteBuffer.allocate(unwrap(bytes).size)
      unwrap(bytes).foreach { byte =>
        val _ = buffer.put(byte)
      }
      buffer.flip()
