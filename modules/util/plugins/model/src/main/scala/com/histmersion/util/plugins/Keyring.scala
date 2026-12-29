package com.histmersion
package util.plugins

import kernel.Secret
import plugin.api.{Credential, Plugin, SecretVault}

import java.util.concurrent.atomic.AtomicReference

final class Keyring(val plugin: Plugin.Info.Id):
  private val held = AtomicReference(Map.empty[Credential.Setting, Secret[SecretVault.Revealed]])

  def credential(setting: Credential.Setting): Option[Secret[SecretVault.Revealed]] = held.get().get(setting)

  def admitted(credentials: Map[PluginSet.Held, Secret[SecretVault.Revealed]]): Unit =
    held.set(owned(credentials))

  def settle(generation: PluginSet): Unit =
    held.set(owned(generation.credentials))

  private def owned(
      credentials: Map[PluginSet.Held, Secret[SecretVault.Revealed]]
  ): Map[Credential.Setting, Secret[SecretVault.Revealed]] =
    credentials.collect {
      case (PluginSet.Held(owner, setting), secret) if owner == plugin =>
        setting -> secret
    }
