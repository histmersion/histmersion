package com.histmersion
package util.settings

import domain.kernel.problem.{Outcome, Problem as KernelProblem}
import kernel.Newtype
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure

import java.util.Locale

import scala.util.matching.Regex

final case class Setting(
    key: Setting.Key,
    section: Setting.Section,
    kind: Setting.Kind,
    doc: Option[Setting.Doc],
    default: Option[Setting.Value],
    variable: Option[Setting.Variable],
    change: Setting.Change,
    credential: Option[Setting.Credential]
) derives CanEqual

object Setting:
  type Key = Key.T
  object Key extends Newtype[String, Pure]:
    extension (key: Key)
      def leaf: Key = carry(unwrap(key).substring(unwrap(key).lastIndexOf('.') + 1))
      def section: Section = Section.lift.carried(carry(unwrap(key).split('.').lift(1).getOrElse(unwrap(key))))
      def under(prefix: Key): Placement =
        if unwrap(key) == unwrap(prefix) || unwrap(key).startsWith(unwrap(prefix) + ".") then Placement.Inside
        else Placement.Outside
      def endsWith(suffix: Key): Placement =
        if unwrap(key).endsWith(unwrap(suffix)) then Placement.Inside else Placement.Outside
      def reach: Reach =
        val text = unwrap(key).toLowerCase(Locale.ROOT)
        val leaf = text.substring(text.lastIndexOf('.') + 1)
        if administrativeBlocks.exists(block => text == block || text.startsWith(s"$block.")) ||
          administrativeLeaves.exists(leaf.contains)
        then Reach.Administrative
        else Reach.Ordinary

    private def administrativeBlocks: Vector[String] = Vector(
      "histmersion.auth",
      "histmersion.people",
      "histmersion.db",
      "histmersion.runtime",
      "histmersion.plugins",
      "histmersion.plugin-host",
      "histmersion.server.host",
      "histmersion.server.public-url",
      "histmersion.agents.system-roles",
      "histmersion.agents.runtimes"
    )

    private def administrativeLeaves: Vector[String] =
      Vector(
        "command",
        "args",
        "home",
        "url",
        "dir",
        "path",
        "bin",
        "exec",
        "key",
        "token",
        "password",
        "secret",
        "curl"
      )

  enum Reach derives CanEqual:
    case Ordinary, Administrative

  enum Placement derives CanEqual:
    case Inside, Outside

  type Section = Section.T
  object Section extends Newtype[String, Pure]

  type Doc = Doc.T
  object Doc extends Newtype[String, Pure]

  type Value = Value.T
  object Value extends Newtype[String, Pure]:
    extension (value: Value)
      def redacted: Value =
        carry(
          userinfo.replaceAllIn(
            unwrap(value),
            found => Regex.quoteReplacement(Option(found.group(1)).fold("")(identity) + "***@")
          )
        )

    private def userinfo = "([A-Za-z][A-Za-z0-9+.-]*://[^/@\\s:\"]*:)[^/@\\s\"]*@".r

  type Variable = Variable.T
  object Variable extends Newtype[String, Pure]

  enum Kind derives CanEqual:
    case Text, Number, Flag, Items, Any

  enum Change derives CanEqual:
    case Rebuilt
    case SetOnce(reason: Restart)

  enum Restart derives CanEqual:
    case Listener, RequestTimeout, ShutdownGrace, OcrPool, LogQueue, Access, AgentPool, AgentPoolSize, LlmCalls,
      BundledRuntime, Outbound, DatasetCredits

  enum Credential derives CanEqual:
    case FromEnvironment, Reference

  enum Source derives CanEqual:
    case Default, File, Environment

  enum Form derives CanEqual:
    case Unset, Environment, Vault, Literal, Plain

  final case class Disclosure(form: Form, shown: Option[Text]) derives CanEqual

  object Disclosure:
    def unset: Disclosure = Disclosure(Form.Unset, None)

  type Text = Text.T
  object Text extends Newtype[String, Pure]:
    extension (text: Text)
      def disclosed(rule: Credential): Disclosure =
        val trimmed = unwrap(text).trim
        val form =
          if trimmed.isEmpty then Form.Unset
          else
            rule match
              case Credential.FromEnvironment => Form.Plain
              case Credential.Reference       => referenced(trimmed)
        form match
          case Form.Environment | Form.Vault => Disclosure(form, Some(carry(trimmed)))
          case Form.Literal                  => Disclosure(form, Some(Text("value:***")))
          case Form.Unset | Form.Plain       => Disclosure(form, None)

    private def referenced(trimmed: String): Form =
      trimmed.indexOf(':') match
        case colon if colon <= 0 => Form.Plain
        case colon               =>
          val scheme = trimmed.take(colon)
          val rest = trimmed.drop(colon + 1).trim
          scheme match
            case "value" => if rest.nonEmpty then Form.Literal else Form.Plain
            case "env"   => if EnvironmentName.matches(rest) then Form.Environment else Form.Plain
            case _       => if VaultName.matches(scheme) && rest.nonEmpty then Form.Vault else Form.Plain

    private def EnvironmentName = "[A-Za-z_][A-Za-z0-9_]*".r
    private def VaultName = "[a-z0-9][a-z0-9-]*".r

  final case class Reading(
      setting: Setting,
      inFile: Option[Value],
      effective: Option[Value],
      source: Source,
      credential: Option[Disclosure],
      lock: Option[Lock]
  ) derives CanEqual

  enum Lock derives CanEqual:
    case Substituted
    case Included(file: Lock.File)

  object Lock:
    type File = File.T
    object File extends Newtype[String, Pure]

  type Line = Line.T
  object Line extends Newtype[Int, Pure]

  enum Problem extends KernelProblem derives CanEqual:
    case Unreadable(line: Option[Line])
    case Mistyped(variable: Variable, kind: Kind)
    case Malformed(key: Key)
    case Undeclared(keys: NonEmptyVector[Key])

    def outcome: Outcome = this match
      case Unreadable(_)  => Outcome.Usage
      case Mistyped(_, _) => Outcome.Usage
      case Malformed(_)   => Outcome.Usage
      case Undeclared(_)  => Outcome.Usage

    def sentence: Page.Sentence = this match
      case Unreadable(_)         => Page.Sentence("the settings file does not parse")
      case Mistyped(variable, _) => Page.Sentence.lift.carried(variable).followedBy(" is not of its setting's kind")
      case Malformed(key)        => Page.Sentence.lift.carried(key).followedBy(" does not parse as its setting's kind")
      case Undeclared(keys)      =>
        keys
          .map(key => Page.Sentence.lift.carried(key))
          .reduceLeft((listed, next) => listed.joined(", ", next))
          .followedBy(
            if keys.length == 1 then " is no setting: the settings are not read with a key they do not know"
            else " are no settings: the settings are not read with keys they do not know"
          )
