package com.histmersion
package pluginhost

import com.histmersion.plugin.*
import org.ekrich.config.Config

import scala.jdk.CollectionConverters.*
import io.github.iltotore.iron.constraint.any.Pure

final case class HostServices(
    http: () => Plugin.Http,
    env: Config,
    log: (
        HostServices.PluginId,
        Boolean,
        HostServices.Line
    ) => Unit,
    quota: HostServices.Upstream => UpstreamQuota = _ => UpstreamQuota.Unlimited,
    files: LocalFiles = LocalFiles.Unavailable,
    processes: Processes = Processes.Unavailable
)

object HostServices:
  type PluginId = PluginId.T
  object PluginId extends Newtype[String, Pure]
  type Line = Line.T
  object Line extends Newtype[String, Pure]
  type Upstream = Upstream.T
  object Upstream extends Newtype[String, Pure]

  type Quotas = String => UpstreamQuota
