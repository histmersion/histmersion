package com.histmersion
package plugins.vaults

import scala.annotation.tailrec
import com.histmersion.plugin.*
import com.histmersion.plugin.Plugin.Config.given

import scala.concurrent.duration.*
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.plugin.Processes
import com.histmersion.plugin.Secret
import com.histmersion.lint.{tolerated, LintRule}

object KeePassXcSession:
  type Command = Command.T
  object Command extends Newtype[String, Pure]
  type Entry = Entry.T
  object Entry extends Newtype[String, Pure]
  type Prompt = Prompt.T
  object Prompt extends Newtype[String, Pure]
  type Segment = Segment.T
  object Segment extends Newtype[String, Pure]:
    type From = From.T
    object From extends Newtype[Int, Pure]

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def prompt(out: Processes.Result.Out): Option[Prompt] =
    Option.when(out.value.endsWith("> "))(Prompt(out.value.substring(out.value.lastIndexOf('\n') + 1)))

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def sendable(entry: Entry, attribute: Vaults.Field): Boolean =
    !entry.value.exists(_.isControl) && !attribute.value.exists(_.isControl)

  def escape(s: String): String =
    s.flatMap(c => if c == ' ' || c == '\t' || c == '"' || c == '\\' then s"\\$c" else c.toString)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(LintRule.G44PlainDef, "pending G1 (the parameter takes the newtype, not its raw value)")
  def command(attribute: Vaults.Field, entry: Entry): Command =
    Command(s"show -q -a ${escape(attribute.value)} ${escape(entry.value)}")

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def segment(out: Processes.Result.Out, from: Segment.From, prompt: Prompt): Option[Segment] =
    Option
      .when(out.value.length >= from.value + prompt.value.length && out.value.endsWith(prompt.value))(
        Segment(out.value.substring(from.value, out.value.length - prompt.value.length))
      )

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def answer(segment: Segment, command: Command): Secret.Resolved =
    val body =
      List(command.value + "\r\n", command.value + "\n")
        .find(segment.value.startsWith)
        .fold(segment.value)(e => segment.value.drop(e.length))
    Secret.Resolved(Subprocess.value(Processes.Result.Out(body)).value)
