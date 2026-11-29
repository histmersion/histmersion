package com.histmersion
package cli
import com.histmersion.util.json.RawJson.*
import com.histmersion.util.json.Cursor

import com.histmersion.api.Paging
import io.github.iltotore.iron.RefinedType
import com.histmersion.lint.{tolerated, LintRule}

object PageCmd:

  def next[C](command: String, opts: List[(String, Option[String])], cursor: C)(using RefinedType.Mirror[C]): String =
    val set = opts.collect { case (k, Some(v)) => s"--$k ${quote(v)}" }
    (List(s"histmersion $command") ++ set ++ List(s"--before ${quote(s"$cursor")}")).mkString(" ")

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def older(page: Paging.Page, command: String, opts: List[(String, Option[String])]): Option[Paging.OlderLine.Text] =
    Paging.olderLine(page, c => Paging.OlderLine.Text(s"`${next(command, opts, c)}`"))

  private def quote(v: String): String =
    if v.nonEmpty && v.forall(c => c.isLetterOrDigit || "-_.:/@".contains(c)) then v
    else "'" + v.replace("'", "'\\''") + "'"
