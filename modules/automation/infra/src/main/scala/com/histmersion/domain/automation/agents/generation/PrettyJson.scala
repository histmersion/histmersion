package com.histmersion
package domain.automation.agents.generation

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec

object PrettyJson:
  def written(json: Json): String = laid(json, depth = 0) + "\n"

  def text(value: String): Json = Json.fromString(value)

  def texts(values: Vector[String]): Json = Json.arr(values.map(text)*)

  def compact(json: Json): String = writeToString(json)(using JsonCodec.jsonValueCodec)

  private def indent(depth: Int): String = "  " * depth

  private def laid(json: Json, depth: Int): String = json match
    case Json.Arr(values) if values.isEmpty => s"[\n${indent(depth)}]"
    case Json.Arr(values)                   =>
      values
        .map(value => indent(depth + 1) + laid(value, depth + 1))
        .mkString("[\n", ",\n", s"\n${indent(depth)}]")
    case Json.Obj(fields) if fields.isEmpty => s"{\n${indent(depth + 1)}\n${indent(depth)}}"
    case Json.Obj(fields)                   =>
      fields.fields
        .map((key, value) => s"${indent(depth + 1)}${compact(text(key))}: ${laid(value, depth + 1)}")
        .mkString("{\n", ",\n", s"\n${indent(depth)}}")
    case scalar => compact(scalar)
