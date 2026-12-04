package com.histmersion.architecture

import java.nio.file.Path
import scala.util.matching.Regex

final case class TopLevel(name: String, part: String, kind: String, file: Path)

object TopLevel:
  private val modifiers = "(?:(?:final|sealed|abstract|case|opaque|private|protected|inline|open|transparent)\\s+)*"
  private def declaration: Regex =
    (modifiers + "(?:class|trait|object|enum|type)\\s+([A-Za-z_][A-Za-z0-9_]*)(?:[^A-Za-z0-9_].*)?").r

  def names(source: String): List[String] =
    source.linesIterator.flatMap { case declaration(name) => Option(name); case _ => None }.toList.distinct

  def in(source: String, part: String, kind: String, file: Path): List[TopLevel] =
    names(source).map(name => TopLevel(name = name, part = part, kind = kind, file = file))

  def conflicts(definitions: List[TopLevel]): List[List[TopLevel]] =
    definitions
      .groupBy(definition => (definition.kind, definition.name))
      .values
      .map(_.distinctBy(_.file))
      .filter(_.lengthCompare(1) > 0)
      .toList
      .sortBy(group => group.map(_.name).mkString)

  def report(conflict: List[TopLevel]): String =
    conflict
      .map(definition => s"${definition.part}: ${definition.file.toString}")
      .mkString(
        s"[E-CONCEPT] ${conflict.map(_.name).distinct.mkString} is defined twice among the ${conflict.map(_.kind).distinct.mkString} parts: one concept, one type per layer (",
        ", ",
        ")"
      )
