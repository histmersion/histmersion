package com.histmersion
package plugins.fetchers
import com.histmersion.util.problem.{Problem, Problems}

import com.histmersion.plugin.Plugin
import com.histmersion.plugin.Registry
final class LandingPlugin extends FetcherPlugin("oa-landing"):
  type Config = LandingConfig
  def register(c: LandingConfig, ctx: Plugin.Context): Either[Problems, Unit] =
    ctx.sourceFetchers
      .add(Registry.AddId("landing"), OpenAccess(c.acquire, () => ctx.http, ctx.log).landing(c.unpaywallEmail))
