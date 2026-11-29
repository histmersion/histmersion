package com.histmersion
package util.storage

import com.histmersion.{ByteCount, ByteOffset, Sha256}

import java.io.InputStream
import java.nio.ByteBuffer
import java.time.Instant
import com.histmersion.util.basemap.PmTiles
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{atBoundary, BoundaryKind}

@atBoundary(BoundaryKind.Process, "reads a stored file by stream, position or mapping")
trait Blob:
  def key: Store.Key

  def where: Blob.Location
  def size: ByteCount
  def modified: Instant
  def open(): InputStream
  def bytes(): ByteSource.Content
  def text(): Blob.Text
  def sha256(): Sha256

  def readAt(offset: ByteOffset, length: PmTiles.ByteLength): ByteSource.Content

  def reader(): RandomReader

  def mapped(): ByteBuffer

  final def asSource: ByteSource =
    val blob = this
    new ByteSource:
      def size: ByteCount = blob.size
      def open(): InputStream = blob.open()

object Blob:
  type Location = Location.T
  object Location extends Newtype[String, Pure]
  type Text = Text.T
  object Text extends Newtype[String, Pure]:
    extension (text: Text) def trimmed: String = text.value.trim
