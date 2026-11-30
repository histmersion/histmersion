package com.histmersion
package api.automation

import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}
import com.histmersion.api.Wording
enum ProviderKind(val wire: ProviderKind.Wire) derives CanEqual:
  case Anthropic extends ProviderKind(ProviderKind.Wire("anthropic"))
  case OpenAI extends ProviderKind(ProviderKind.Wire("openai"))
  case Local extends ProviderKind(ProviderKind.Wire("local"))
  case ClaudeCode extends ProviderKind(ProviderKind.Wire("claude-code"))

  case Codex extends ProviderKind(ProviderKind.Wire("codex"))

  case Opencode extends ProviderKind(ProviderKind.Wire("opencode"))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  case Plugin(name: Plugin.Name) extends ProviderKind(ProviderKind.Wire(name.value))

  def isCli: Boolean = (this == ClaudeCode || this == Codex || this == Opencode)

object ProviderKind:
  object Plugin:
    type FilePath = FilePath.T
    object FilePath extends Newtype[String, Pure]:
      given Display[T] = Display(_.value)
      def atTop(fileName: String): FilePath = FilePath(fileName)
      def inLib(fileName: String): FilePath = FilePath(s"lib/$fileName")
    export Wording.Id
    type Name = Name.T
    object Name extends Newtype[String, Pure]

  type Wire = Wire.T
  object Wire extends Newtype[String, Pure]

  type NamesKnown = NamesKnown.T
  object NamesKnown extends Newtype[String, Pure]

  val values: List[ProviderKind] = List(Anthropic, OpenAI, Local, ClaudeCode, Codex, Opencode)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def parse(s: Wire, known: Set[Plugin.Name] = Set.empty): Option[ProviderKind] =
    val t = (s).value.trim.toLowerCase(java.util.Locale.ROOT)
    values.find(_.wire == Wire(t)).orElse(Option.when(known(Plugin.Name(t)))(Plugin(Plugin.Name(t))))

  def names(known: Set[Plugin.Name] = Set.empty): String = wires(known).mkString(", ")

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def wires(known: Set[Plugin.Name]): Vector[String] =
    (values.map(_.wire.value: String) ++ known.toList
      .map(n => n.value: String)
      .sorted
      .filterNot(k => values.exists(_.wire.value == k))).toVector
