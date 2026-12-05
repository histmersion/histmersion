package com.histmersion.util.plugins

import com.histmersion.kernel.Secret
import com.histmersion.plugin.api.{Credential, Plugin, SecretVault}
import java.util.concurrent.atomic.AtomicReference

final class Keyring(plugin: Plugin.Info.Id):
  private val held = AtomicReference(Map.empty[Credential.Setting, Secret[SecretVault.Revealed]])

  def credential(setting: Credential.Setting): Option[Secret[SecretVault.Revealed]] = held.get().get(setting)

  def settle(generation: PluginSet): Unit =
    held.set(generation.credentials.collect {
      case (PluginSet.Held(owner, setting), secret) if owner == plugin =>
        setting -> secret
    })
