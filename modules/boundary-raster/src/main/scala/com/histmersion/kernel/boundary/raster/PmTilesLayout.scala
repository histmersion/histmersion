package com.histmersion.kernel.boundary.raster

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure

object PmTilesLayout:
  type Bytes = Bytes.T
  object Bytes extends Newtype[Long, Pure]:
    def long(bytes: Bytes): Long = unwrap(bytes)

  type Entries = Entries.T
  object Entries extends Newtype[Int, Pure]:
    def int(entries: Entries): Int = unwrap(entries)

  def header: Bytes = Bytes(127L)
  def prefix: Bytes = Bytes(16384L)
  def leaf: Entries = Entries(4096)
  def maximumEntry: Bytes = Bytes(64L)
