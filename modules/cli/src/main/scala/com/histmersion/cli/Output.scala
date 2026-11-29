package com.histmersion
package cli
import com.histmersion.util.json.RawJson.*
import com.github.plokhotnyuk.jsoniter_scala.core.JsonValueCodec

import com.histmersion.util.console.Console
import com.histmersion.lint.{atBoundary, BoundaryKind}
import com.histmersion.lint.{tolerated, LintRule}

@atBoundary(BoundaryKind.CliArgs, "prints a command answer to the terminal as Markdown or as the server's JSON")
object Output:

  val JsonHelp: String = "Print the raw JSON response instead of Markdown"

  val FailureJsonHelp: String =
    "Print a failure as JSON ({\"problems\": [...]}, as the API answers it); the answer itself is text"

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def json[A: JsonValueCodec](a: A): String = a.asJson.spaces2

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G47Self, "pending G47 (no FQN noise)")
  def render[A: JsonValueCodec](json: Cli.JsonOutput, a: A)(markdown: A => String): String =
    json.choose(Output.json(a), markdown(a))

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def emit[A: JsonValueCodec](json: Cli.JsonOutput, a: A)(markdown: A => String)(using console: Console): Unit =
    Cli.out.println(render(json, a)(markdown))
