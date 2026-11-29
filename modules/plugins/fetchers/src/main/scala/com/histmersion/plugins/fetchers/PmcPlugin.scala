package com.histmersion
package plugins.fetchers
import com.histmersion.util.problem.{Problem, Problems}

import com.histmersion.plugin.Plugin
import com.histmersion.plugin.Registry
import com.histmersion.lint.{tolerated, LintRule}
@tolerated(LintRule.G9Prefix, "pending G9 (namespaces, not prefixes)")
final class PmcPlugin extends FetcherPlugin("pmc"):
  type Config = HostAcquire
  def register(c: HostAcquire, ctx: Plugin.Context): Either[Problems, Unit] =
    val pmc = Pmc(c.acquire, () => ctx.http)
    ctx.sourceFetchers
      .add(Registry.AddId("pmc"), pmc.pdfStep)
      .flatMap(_ => ctx.sourceFetchers.add(Registry.AddId("pmc-text"), pmc.textStep))
