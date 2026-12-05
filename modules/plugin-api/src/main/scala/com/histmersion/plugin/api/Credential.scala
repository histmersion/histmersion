package com.histmersion.plugin.api

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure

/** A credential of the plugin's settings, as a handle: the host resolves its reference (`env:NAME`, `<vault>:<name>`,
  * `value:<literal>`) once every plugin of the generation has registered, and keeps the value; a reference that does
  * not resolve withdraws the plugin from the generation. A plugin attaches it to a request
  * ([[Http.Header.Value.Hidden]]) and never reads it; its `toString` names the setting, never the value.
  */
final case class Credential(setting: Credential.Setting)

object Credential:
  type Setting = Setting.T
  object Setting extends Newtype[String, Pure]
