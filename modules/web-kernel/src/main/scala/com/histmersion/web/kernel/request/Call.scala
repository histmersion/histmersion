package com.histmersion
package web.kernel.request

import api.kernel.operation.{Command, Input}

import org.scalajs.dom.Blob

import java.nio.charset.StandardCharsets
import java.util.Locale

final case class Call(
    method: Command.Method,
    segments: Vector[String],
    query: Vector[(String, String)],
    body: Option[String],
    entity: Option[Input.Entity] = None,
    upload: Option[Blob] = None
):
  def segment(text: String): Call = Call(method, segments :+ text, query, body, entity, upload)
  def parameters(name: String, values: Seq[String]): Call =
    Call(method, segments, query ++ values.map(value => name -> value), body, entity, upload)
  def carrying(text: String): Call = Call(method, segments, query, Some(text), entity, upload)
  def carrying(file: Blob): Call = Call(method, segments, query, body, entity, Some(file))

  def path: String =
    val encoded = segments.map(Call.component).mkString("/", "/", "")
    if query.isEmpty then encoded
    else
      encoded + query.map((name, value) => s"${Call.component(name)}=${Call.component(value)}").mkString("?", "&", "")

object Call:
  def to(method: Command.Method): Call = Call(method, Vector.empty, Vector.empty, None)

  private def unreserved(char: Char): Boolean =
    (char >= 'A' && char <= 'Z') || (char >= 'a' && char <= 'z') || (char >= '0' && char <= '9') ||
      "-_.~".contains(char)

  private def escaped(byte: Int): String =
    val hex = Integer.toHexString(byte).toUpperCase(Locale.ROOT)
    if hex.length == 1 then s"%0$hex" else s"%$hex"

  def component(text: String): String =
    text
      .getBytes(StandardCharsets.UTF_8)
      .map(byte => byte & 0xff)
      .map(byte => if unreserved(byte.toChar) then byte.toChar.toString else escaped(byte))
      .mkString
