package com.histmersion.util.plugins

import com.histmersion.plugin.api.{Http, Log, Plugin, Registry, SecretVault}

final case class PluginContext(log: Log, http: Http, secretVaults: Registry[SecretVault]) extends Plugin.Context

object PluginContext:
  def ungranted: Http = new Http:
    def get(url: Http.Url, headers: Vector[Http.Header]): Either[Plugin.Failure, Http.Answer] =
      Left(Plugin.Failure.Broken(Plugin.Failure.Breakage.Ungranted))
