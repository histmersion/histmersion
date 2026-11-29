package com.histmersion
package domain.library.acquisition

import com.histmersion.config.LoadedConfig
import com.histmersion.pluginhost.FetchChain
import com.histmersion.util.plugins.Plugins
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.util.plugins.Plugin
import com.histmersion.lint.{tolerated, LintRule}

object OaFetch:
  type Bytes = Bytes.T
  object Bytes extends Newtype[Array[Byte], Pure]
  type Md5 = Md5.T
  object Md5 extends Newtype[String, Pure]

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def apply(loaded: LoadedConfig, http: Http, core: CoreBudget): FetchChain =
    val g = Plugins.fetchers(
      loaded,
      () => HttpPlugin(http),
      CoreBudget.quotas(core, CoreBudget.limits(loaded.config.acquire.core))
    )
    val cfg = loaded.config.acquire
    FetchChain
      .of(
        scala.collection.immutable.ListMap.from(
          g.registries.sourceFetchers.iterator.map((k, v) => Plugin.Id.assume(k.value) -> v)
        ),
        cfg.chainIds.flatMap(c => Plugin.Id.option(c.value)),
        FetchChain.AllowUnauthorised(cfg.allowUnauthorised.value),
        plugins = g.registered.map(p => Plugin.Id.assume(p.value))
      )
      ._1

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def md5(b: Bytes): Option[Md5] =
    scala.util
      .Try(java.security.MessageDigest.getInstance("MD5").digest(b.value).map("%02x".format(_)).mkString)
      .toOption
      .map(Md5(_))
