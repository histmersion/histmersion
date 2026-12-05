package com.histmersion.util.plugins

import com.histmersion.plugin.api.{Http, Log, Plugin, Registry, SecretVault}

final case class PluginContext(log: Log, http: Http, secretVaults: Registry[SecretVault]) extends Plugin.Context
