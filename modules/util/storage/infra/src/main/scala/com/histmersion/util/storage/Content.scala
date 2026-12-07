package com.histmersion.util.storage

import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets

final class Content private (bytes: IArray[Byte]):
  def toBytes: IArray[Byte] = bytes
  def text: String = String(Array.from(bytes), StandardCharsets.UTF_8)
  def size: Long = bytes.length.toLong
  def sameAs(other: Content): Boolean = bytes.sameElements(other.toBytes)

object Content:
  def from(bytes: IterableOnce[Byte]^): Content = Content(IArray.from(bytes))

  def of(bytes: IArray[Byte]): Content = Content(bytes)
  def joined(parts: Vector[Content]): Content =
    val bytes = ByteArrayOutputStream()
    parts.foreach(part => part.toBytes.foreach(byte => bytes.write(byte.toInt)))
    Content(IArray.unsafeFromArray(bytes.toByteArray))

  def utf8(text: String): Content = Content(IArray.unsafeFromArray(text.getBytes(StandardCharsets.UTF_8)))
  def ofVector(bytes: Vector[Byte]): Content = Content(IArray.unsafeFromArray(Array.from(bytes)))
