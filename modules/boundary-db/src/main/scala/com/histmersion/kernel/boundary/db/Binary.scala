package com.histmersion
package kernel.boundary.db

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import java.util.Arrays

import scala.collection.immutable.ArraySeq

type Binary = Binary.T

object Binary extends Newtype[ArraySeq[Byte], Pure]:
  def from(bytes: IterableOnce[Byte]): Binary = carry(ArraySeq.from(bytes))
  def vector(bytes: Binary): Vector[Byte] = unwrap(bytes).toVector
  private[db] def read(row: Array[Byte]): Binary = carry(ArraySeq.unsafeWrapArray(Arrays.copyOf(row, row.length)))
