package com.histmersion
package server

import io.netty.buffer.{ByteBuf, Unpooled}

import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets.UTF_8
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.GZIPInputStream

object ByteFixture:
  def of(text: String): Vector[Byte] = text.getBytes(UTF_8).toVector

  def text(bytes: Vector[Byte]): String = UTF_8.decode(owned(bytes)).toString

  def size(text: String): Int = text.getBytes(UTF_8).length

  def digest(bytes: Vector[Byte]): String =
    val digest = MessageDigest.getInstance("SHA-256")
    digest.update(owned(bytes))
    digest.digest().toVector.map(byte => f"${byte & 0xff}%02x").mkString

  def owned(bytes: Vector[Byte]): ByteBuffer =
    val buffer = ByteBuffer.allocate(bytes.size)
    bytes.foreach(byte => buffer.put(byte))
    buffer.flip()

  def buffer(bytes: Vector[Byte]): ByteBuf = Unpooled.wrappedBuffer(owned(bytes))

  def streamed[A](bytes: Vector[Byte])(read: InputStream => A): A =
    val input = Streamed(bytes)
    try read(input)
    finally input.close()

  def base64(bytes: Vector[Byte]): String = UTF_8.decode(Base64.getEncoder.encode(owned(bytes))).toString

  def gunzipped[A](bytes: Vector[Byte])(read: InputStream => A): A =
    val input = GZIPInputStream(Streamed(bytes))
    try read(input)
    finally input.close()

  final private class Streamed(bytes: Vector[Byte]) extends InputStream:
    private val next = AtomicInteger(0)

    override def read(): Int =
      val at = next.getAndIncrement()
      if at < bytes.size then bytes(at) & 0xff else -1
