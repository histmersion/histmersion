package com.histmersion
package config

import org.ekrich.config.{Config, ConfigFactory, ConfigRenderOptions}

import scala.jdk.CollectionConverters.*
import hearth.kindlings.sconfigderivation.ConfigReader
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{movesTo, FeaturePlace}
import com.histmersion.lint.{tolerated, LintRule}

@movesTo(FeaturePlace.UtilSettings)
object ConfigReload:
  type Key = Key.T
  object Key extends Newtype[String, Pure]

  type Rendered = Rendered.T
  object Rendered extends Newtype[String, Pure]

  val Root = "histmersion"

  def settings(merged: org.ekrich.config.Config): org.ekrich.config.Config =
    if merged.hasPath(Root) then merged.withOnlyPath(Root) else ConfigFactory.empty

  enum SetOnce(val said: String):
    case Listener extends SetOnce("the listener is bound once")
    case RequestTimeout extends SetOnce("the listener's request timeout is set when it is bound")
    case ShutdownGrace extends SetOnce("the listener's shutdown grace is set when it is bound")
    case Runtime extends SetOnce("the bundled PostgreSQL and converter are started once")
    case AgentPool extends SetOnce("the agent pool is started (or not) at startup")
    case AgentPoolSize extends SetOnce("the size of the agent pool, started once")
    case LlmCalls extends SetOnce("the LLM-call semaphore, sized once")
    case OcrPool extends SetOnce("the size of the OCR worker pool, started once")
    case Access extends SetOnce("who is let in is checked against the bind addresses once, when the listener is bound")
    case LogQueue extends SetOnce("the structured log's queue, sized once")

  val RestartOnly: List[(Key, SetOnce)] = List(
    Key("histmersion.server.host") -> SetOnce.Listener,
    Key("histmersion.server.port") -> SetOnce.Listener,
    Key("histmersion.server.request-timeout-seconds") -> SetOnce.RequestTimeout,
    Key("histmersion.server.shutdown-grace-seconds") -> SetOnce.ShutdownGrace,
    Key("histmersion.runtime") -> SetOnce.Runtime,
    Key("histmersion.agents.enabled") -> SetOnce.AgentPool,
    Key("histmersion.agents.max-concurrent-runs") -> SetOnce.AgentPoolSize,
    Key("histmersion.agents.max-llm-calls-in-flight") -> SetOnce.LlmCalls,
    Key("histmersion.converter.parallelism") -> SetOnce.OcrPool,
    Key("histmersion.log.queue-size") -> SetOnce.LogQueue,
    Key("histmersion.auth.trusted-networks") -> SetOnce.Access,
    Key("histmersion.auth.authenticated-networks") -> SetOnce.Access,
    Key("histmersion.auth.refused-networks") -> SetOnce.Access,
    Key("histmersion.auth.proxy-networks") -> SetOnce.Access,
    Key("histmersion.auth.trusted-as") -> SetOnce.Access,
    Key("histmersion.auth.hosts") -> SetOnce.Access,
    Key("histmersion.auth.origins") -> SetOnce.Access
  )

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def restartOnly(key: Key): Boolean = RestartOnly.exists((k, _) => HotPlan.keyMatches(key, k))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def leaves(c: org.ekrich.config.Config): Map[Key, Rendered] =
    c.entrySet.asScala.iterator
      .map(e => Key(e.getKey) -> Rendered(e.getValue.render(ConfigRenderOptions.concise)))
      .toMap

  def changed(before: org.ekrich.config.Config, after: org.ekrich.config.Config): List[Key] =
    val a = leaves(settings(before))
    val b = leaves(settings(after))
    (a.keySet ++ b.keySet).filter(k => a.get(k) != b.get(k)).toList.sorted

  def split(changed: List[Key]): (List[Key], List[Key]) = changed.partition(k => !restartOnly(k))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def effective(
      running: org.ekrich.config.Config,
      next: org.ekrich.config.Config,
      changed: List[Key]
  ): org.ekrich.config.Config =
    changed.filter(restartOnly).foldLeft(settings(next)) { (c, k) =>
      if running.hasPath(k.value) then c.withValue(k.value, running.getValue(k.value)) else c.withoutPath(k.value)
    }

  final case class Config(
      watch: Config.Watch,
      watchDebounceMs: Config.WatchDebounceMs,
      drainSeconds: Config.DrainSeconds
  ) derives ConfigReader

  object Config:
    type Watch = Watch.T
    object Watch extends Newtype[Boolean, Pure]
    type WatchDebounceMs = WatchDebounceMs.T
    @tolerated(LintRule.G9Prefix, "pending G9 (namespaces, not prefixes)")
    object WatchDebounceMs extends Newtype[Int, Pure]
    type DrainSeconds = DrainSeconds.T
    object DrainSeconds extends Newtype[Int, Pure]
