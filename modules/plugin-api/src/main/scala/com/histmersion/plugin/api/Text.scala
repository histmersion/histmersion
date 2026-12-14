package com.histmersion
package plugin.api

import java.net.{URLDecoder, URLEncoder}
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.{HexFormat, Locale}

import scala.caps.assumeSafe
import scala.language.experimental.captureChecking

@assumeSafe
object Text:
  def lower(text: String): String = text.toLowerCase(Locale.ROOT)
  def bytes(bytes: Vector[Byte]): IArray[Byte] = IArray.from(bytes)
  def utf8(bytes: IArray[Byte]): String = String(bytes.iterator.toArray, StandardCharsets.UTF_8)
  def utf8(bytes: IArray[Byte], limit: Int): String =
    String(bytes.iterator.take(limit.max(0)).toArray, StandardCharsets.UTF_8)
  def utf8Bytes(text: String): IArray[Byte] = IArray.from(text.getBytes(StandardCharsets.UTF_8))
  def latin1(bytes: IArray[Byte]): String = String(bytes.iterator.toArray, StandardCharsets.ISO_8859_1)
  def latin1(bytes: IArray[Byte], limit: Int): String =
    String(bytes.iterator.take(limit.max(0)).toArray, StandardCharsets.ISO_8859_1)
  def form(text: String): String = URLEncoder.encode(text, StandardCharsets.UTF_8)
  def decodeForm(text: String): Option[String] =
    try Some(URLDecoder.decode(text, StandardCharsets.UTF_8))
    catch case _: IllegalArgumentException => None
  def md5(bytes: IArray[Byte]): String =
    HexFormat.of.formatHex(MessageDigest.getInstance("MD5").digest(bytes.iterator.toArray))
