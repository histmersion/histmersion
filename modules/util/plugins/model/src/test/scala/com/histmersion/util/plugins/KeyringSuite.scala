package com.histmersion.util.plugins

import com.histmersion.kernel.Secret
import com.histmersion.plugin.api.{Credential, Plugin, SecretVault}
import munit.FunSuite

final class KeyringSuite extends FunSuite:
  private val keyed = Plugin.Info.Id("zq-keyed")
  private val other = Plugin.Info.Id("zq-other")
  private val setting = Credential.Setting("api-key")
  private val mine = SecretVault.Revealed("zq-mine")
  private val theirs = SecretVault.Revealed("zq-theirs")

  private def generation(holders: (Plugin.Info.Id, SecretVault.Revealed)*): PluginSet =
    PluginSet(
      Vector.empty,
      Vector.empty,
      Vector.empty,
      holders.map((plugin, value) => PluginSet.Held(plugin, setting) -> Secret(value)).toMap,
      Vector.empty
    )

  test("a keyring holds nothing until its generation settles, then only its own plugin's credentials"):
    val keyring = Keyring(keyed)
    assertEquals(keyring.credential(setting).isDefined, false)
    keyring.settle(generation(keyed -> mine, other -> theirs))
    assert(keyring.credential(setting).exists(_.verifies(mine)(_ == _)))
    keyring.settle(generation(other -> theirs))
    assertEquals(keyring.credential(setting).isDefined, false)
