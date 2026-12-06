package com.histmersion.plugin.api

final case class Credential(setting: Credential.Setting)

@scala.caps.assumeSafe
object Credential:
  type Setting = Setting.T
  object Setting extends Plugin.Value[String]
