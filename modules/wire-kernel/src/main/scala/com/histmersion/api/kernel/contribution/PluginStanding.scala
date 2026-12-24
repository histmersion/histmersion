package com.histmersion
package api.kernel.contribution

import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given
import kernel.boundary.text.Show.shown

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

enum PluginStanding derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
  case Installed(plugin: PluginStanding.Plugin)
  case Known(plugin: PluginStanding.Plugin)
  case NotInstalled

  def note: String = this match
    case Installed(plugin) => s" (${plugin.shown})"
    case Known(plugin)     => s" (${plugin.shown}, not loaded)"
    case NotInstalled      => " (not installed)"

object PluginStanding:
  type Plugin = Plugin.T
  object Plugin extends Newtype[String, Pure]
