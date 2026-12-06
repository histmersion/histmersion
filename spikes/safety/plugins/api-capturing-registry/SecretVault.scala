package com.histmersion.plugin.api

trait SecretVault:
  def resolve(reference: SecretVault.Reference): Either[Plugin.Failure, SecretVault.Revealed]

@scala.caps.assumeSafe
object SecretVault:
  type Reference = Reference.T
  object Reference extends Plugin.Value[String]

  type Revealed = Revealed.T
  object Revealed extends Plugin.Value[String]
