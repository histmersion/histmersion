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
      val content = ByteBuffer.allocate(buffer.remaining()).array()
      val _ = buffer.duplicate().get(content)
      carry(ArraySeq.unsafeWrapArray(content))

    def sent(bytes: Bytes): ByteBuffer =
      val buffer = ByteBuffer.allocate(unwrap(bytes).size)
      val _ = unwrap(bytes).copyToArray(buffer.array())
      buffer
