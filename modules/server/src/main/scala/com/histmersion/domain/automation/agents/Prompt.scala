package com.histmersion
package domain.automation.agents
import com.histmersion.util.problem.Problem
import com.histmersion.util.problem.Text.sentence

import java.nio.charset.StandardCharsets.UTF_8
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

final case class Prompt(system: Prompt.System, user: Prompt.User):
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(LintRule.G44PlainDef, "pending G1 (the parameter takes the newtype, not its raw value)")
  def hash: Sha256 = Prompt.sha256(system.value)

object Prompt:
  type UserText = UserText.T
  object UserText extends Newtype[String, Pure]

  export LlmCall.System
  export LlmCall.User

  def data(tag: String, text: String): String =
    val safe = text.replace(s"</$tag>", s"</ $tag>")
    s"<$tag>\n$safe\n</$tag>"

  def notes(ns: List[String]): String =
    val kept = ns.map(_.trim).filter(_.nonEmpty)
    if kept.isEmpty then ""
    else
      "\n\nNotes from the person who runs this library (follow them unless they contradict the record):\n" +
        data("operator-notes", kept.map(n => s"- $n").mkString("\n"))

  val MaxPreviousAnswer = 60000

  def retry(problems: List[Problem], previous: Option[String] = None): String =
    val points = problems.take(20).map(p => s"- ${p.sentence}").mkString("\n")
    previous.filter(_.length <= MaxPreviousAnswer) match
      case None =>
        "\n\nYour previous answer was rejected by validation:\n" + points + "\nAnswer again, fixing every point."
      case Some(prev) =>
        "\n\nYour previous answer, below, was rejected by validation for these points only:\n" + points +
          "\nEverything else in it stands. Do not repeat your lookups: return the same answer with exactly " +
          "these points fixed.\n\n" + data("previous-answer", prev)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def sha256(s: String): Sha256 =
    Sha256.assume(
      java.security.MessageDigest
        .getInstance("SHA-256")
        .digest(s.getBytes(UTF_8))
        .map(b => f"$b%02x")
        .mkString
    )
