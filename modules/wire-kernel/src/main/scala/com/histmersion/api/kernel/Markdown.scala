package com.histmersion.api.kernel

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure

type Markdown = Markdown.T

object Markdown extends Newtype[String, Pure]:
  def lines(lines: Seq[String]): Markdown = carry(lines.mkString("\n"))

  def list(items: Seq[String], empty: String): String = if items.isEmpty then empty else items.mkString(", ")
