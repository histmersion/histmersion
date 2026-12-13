package com.histmersion
package kernel.boundary.db

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import scala.collection.immutable.ArraySeq

type Binary = Binary.T

object Binary extends Newtype[ArraySeq[Byte], Pure]:
  def from(bytes: IterableOnce[Byte]): Binary = carry(ArraySeq.from(bytes))
  def vector(bytes: Binary): Vector[Byte] = unwrap(bytes).toVector
