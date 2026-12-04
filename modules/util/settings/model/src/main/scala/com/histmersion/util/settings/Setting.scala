package com.histmersion.util.settings

import com.histmersion.domain.kernel.problem.{Outcome, Problem as KernelProblem}
import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure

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
      def under(prefix: Key): Placement =
        if unwrap(key) == unwrap(prefix) || unwrap(key).startsWith(unwrap(prefix) + ".") then Placement.Inside
        else Placement.Outside
      def endsWith(suffix: Key): Placement =
        if unwrap(key).endsWith(unwrap(suffix)) then Placement.Inside else Placement.Outside

  enum Placement derives CanEqual:
    case Inside, Outside

  type Section = Section.T
  object Section extends Newtype[String, Pure]

  type Doc = Doc.T
  object Doc extends Newtype[String, Pure]

  type Value = Value.T
  object Value extends Newtype[String, Pure]

  type Variable = Variable.T
  object Variable extends Newtype[String, Pure]

  enum Kind derives CanEqual:
    case Text, Number, Flag, Items, Any

  enum Change derives CanEqual:
    case Rebuilt
    case SetOnce(reason: Restart)

  enum Restart derives CanEqual:
    case Listener, RequestTimeout, ShutdownGrace, OcrPool, LogQueue, Access, AgentPool, AgentPoolSize, LlmCalls,
      BundledRuntime

  enum Credential derives CanEqual:
    case FromEnvironment, Reference

  enum Source derives CanEqual:
    case Default, File, Environment

  final case class Reading(setting: Setting, inFile: Option[Value], effective: Option[Value], source: Source)
      derives CanEqual

  type Line = Line.T
  object Line extends Newtype[Int, Pure]

  enum Problem extends KernelProblem derives CanEqual:
    case Unreadable(line: Option[Line])

    def outcome: Outcome = this match
      case Unreadable(_) => Outcome.Usage
