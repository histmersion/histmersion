package com.histmersion
package server.agents
import com.histmersion.util.problem.Problem

import com.histmersion.api.automation.Agents.ProviderKind
import com.histmersion.plugin.*
import com.histmersion.util.plugins.HostProvided

import scala.collection.immutable.ListMap
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.domain.Title
import com.histmersion.lint.{movesTo, FeaturePlace}
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.Direction, "pending G12 (a domain names only lower places)")
@movesTo(FeaturePlace.AutomationAgents)
object BuiltinAi:

  type Reserved = Reserved.T
  object Reserved extends Newtype[String, Pure]

  val runtimes: List[ProviderKind] = List(ProviderKind.ClaudeCode, ProviderKind.Codex, ProviderKind.Opencode)

  val titles: Map[ProviderKind, Title] = Map(
    ProviderKind.ClaudeCode -> Title("Claude Code (claude -p on your login)"),
    ProviderKind.Codex -> Title("Codex CLI (codex exec on your login)"),
    ProviderKind.Opencode -> Title("opencode (opencode run)")
  )

  val entries: List[HostAiProvider] =
    ProviderKind.values.toList.filter(runtimes.contains).map(k => HostAiProvider(pluginOf(k), k))

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def pluginOf(kind: ProviderKind): util.plugins.Plugin.Id =
    util.plugins.Plugin.Id.assume(s"ai-${kind.wire.value}")

  val pluginIds: Set[util.plugins.Plugin.Id] = ProviderKind.values.map(pluginOf).toSet

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def plugins: List[Plugin] = entries.map(e =>
    HostProvided(
      e.plugin,
      _.aiProviders.add(Registry.AddId(e.kind.wire.value), e)
    )
  )

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  val reserved: Set[Reserved] = ProviderKind.values.map(k => Reserved(k.wire.value)).toSet

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def known(
      registered: ListMap[util.plugins.Plugin.Id, AiProvider]
  ): Set[util.plugins.Plugin.Id] = registered.keySet.toSet.filterNot(id => reserved(Reserved(id.value)))

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def lookup(
      kind: ProviderKind,
      registered: ListMap[util.plugins.Plugin.Id, AiProvider]
  ): Either[Problem, AiProvider] =
    registered
      .get(util.plugins.Plugin.Id.assume(kind.wire.value))
      .toRight(
        if reserved(Reserved(kind.wire.value)) then
          Problem.Refused.Disabled(
            Problem.Refused.Feature(s"the ${kind.wire} provider"),
            Problem.SettingKey(s"histmersion.plugins.${pluginOf(kind)}.enabled"),
            None,
            None
          )
        else Problem.NotFound.Entity(Problem.TypeName.of(ProviderKind.Wire), Problem.Raw.of(kind.wire))
      )
