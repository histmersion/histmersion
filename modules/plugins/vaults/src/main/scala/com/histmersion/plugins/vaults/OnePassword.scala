package com.histmersion
package plugins.vaults

import plugin.api.{Credential, Plugin as Spi, Processes, Registry, SecretVault, Settings}

import scala.language.experimental.captureChecking

object OnePassword:
  final class Plugin extends Spi:
    def info: Spi.Info = Spi.Info(Spi.Info.Id("1password"), Spi.Info.Version("0.1.0"), Spi.Spi.current)

    def register(settings: Settings, context: Spi.Context): Either[Spi.Failure, Unit] =
      for
        account <- settings.text(Settings.Key("account"))
        token <- settings.credential(Settings.Key("service-account-token"))
        timeout <- VaultSettings.seconds(settings, Settings.Key("timeout-seconds"))
        _ <- context.secretVaults.add(
          Registry.Id("1password"),
          Vault(account.map(_.plain.trim).filter(_.nonEmpty), token, timeout, context.processes)
        )
      yield ()

  final class Vault(
      account: Option[String],
      token: Option[Credential],
      timeout: Spi.Failure.Seconds,
      processes: Processes^
  ) extends SecretVault:
    def resolve(reference: SecretVault.Reference): Either[Spi.Failure, SecretVault.Revealed] =
      val text = reference.plain.trim
      for
        _ <- Either.cond(VaultReference.plain(text), (), Spi.Failure.Invalid(Spi.Failure.Field("reference")))
        launched <- processes.launch(
          Processes.Launch(
            Settings.Key("cli"),
            (Vector("read", if text.startsWith("op://") then text else s"op://$text") ++
              account.toVector.flatMap(name => Vector("--account", name))).map(VaultReference.argument),
            Vector.empty,
            token.toVector.map(credential =>
              Processes.Variable("OP_SERVICE_ACCOUNT_TOKEN") -> Processes.Part.Hidden(credential)
            ),
            timeout
          )
        )
        revealed <- VaultReference.answered(launched).toRight(refusal(VaultReference.said(launched)))
      yield revealed

  def refusal(said: String): Spi.Failure =
    if Vector("not currently signed in", "sign in", "authorization", "session expired", "locked").exists(said.contains)
    then
      Spi.Failure.Refused(Spi.Failure.Reason("not signed in: unlock the 1Password app, or set service-account-token"))
    else if Vector("isn't an item", "could not find", "not found").exists(said.contains) then Spi.Failure.NotFound
    else Spi.Failure.Refused(Spi.Failure.Reason("op gave no value"))
