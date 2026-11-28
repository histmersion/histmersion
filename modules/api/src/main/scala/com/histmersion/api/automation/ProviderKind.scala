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

  /** The person's own `codex` CLI (`codex exec`) on its ChatGPT plan login. */
  case Codex extends ProviderKind(ProviderKind.Wire("codex"))

  /** `opencode run`; the model is `<provider>/<model>` as opencode names it (`openai/gpt-…`). */
  case Opencode extends ProviderKind(ProviderKind.Wire("opencode"))

  /** A provider a PLUGIN registered under this name (docs/research-plugins.md §22): metered, served through the host's
    * tool loop. Parsed only while such a provider is registered (`known`).
    */
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  case Plugin(name: Plugin.Name) extends ProviderKind(ProviderKind.Wire(name.value))

  /** Runs a local command-line agent (one process per step attempt) rather than an HTTP API. */
  def isCli: Boolean = (this == ClaudeCode || this == Codex || this == Opencode)

object ProviderKind:
  /** The host's own providers, in their order. */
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

  /** A provider name: one of the host's, else one of the `known` plugin providers' (lower case). */
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def parse(s: Wire, known: Set[Plugin.Name] = Set.empty): Option[ProviderKind] =
    val t = (s).value.trim.toLowerCase
    values.find(_.wire == Wire(t)).orElse(Option.when(known(Plugin.Name(t)))(Plugin(Plugin.Name(t))))

  /** The names a reference may use, for an error message: the host's, then the plugins'. */
  def names(known: Set[Plugin.Name] = Set.empty): String = wires(known).mkString(", ")

  /** The wire names of the host's providers, then those of the plugins `known`, sorted. */
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def wires(known: Set[Plugin.Name]): Vector[String] =
    (values.map(_.wire.value: String) ++ known.toList
      .map(n => n.value: String)
      .sorted
      .filterNot(k => values.exists(_.wire.value == k))).toVector
