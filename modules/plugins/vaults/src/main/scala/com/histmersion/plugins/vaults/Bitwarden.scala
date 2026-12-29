package com.histmersion
package plugins.vaults

import plugin.api.{Credential, Plugin as Spi, Processes, Registry, SecretVault, Settings}

import scala.language.experimental.captureChecking

object Bitwarden:
  final class Plugin extends Spi:
    def info: Spi.Info = Spi.Info(Spi.Info.Id("bitwarden"), Spi.Info.Version("0.1.0"), Spi.Spi.current)

    def register(settings: Settings, context: Spi.Context): Either[Spi.Failure, Unit] =
      for
        session <- settings.credential(Settings.Key("session"))
        field <- VaultSettings.field(settings, Settings.Key("field"))
        timeout <- VaultSettings.seconds(settings, Settings.Key("timeout-seconds"))
        _ <- context.secretVaults.add(Registry.Id("bitwarden"), Vault(session, field, timeout, context.processes))
      yield ()

  final class Vault(
      session: Option[Credential],
      field: VaultReference.Field,
      timeout: Spi.Failure.Seconds,
      processes: Processes^
  ) extends SecretVault:
    def resolve(reference: SecretVault.Reference): Either[Spi.Failure, SecretVault.Revealed] =
      for
        asked <- VaultReference.parsed(reference, field)
        launched <- processes.launch(
          Processes.Launch(
            Settings.Key("cli"),
            Vector("get", asked.field.plain, asked.item.plain, "--nointeraction").map(VaultReference.argument),
            Vector.empty,
            session.toVector.map(credential => Processes.Variable("BW_SESSION") -> Processes.Part.Hidden(credential)),
            timeout
          )
        )
        revealed <- VaultReference.answered(launched).toRight(refusal(VaultReference.said(launched)))
      yield revealed

  def refusal(said: String): Spi.Failure =
    if said.contains("vault is locked") || said.contains("not logged in") then
      Spi.Failure.Refused(Spi.Failure.Reason("the vault is locked: run `bw unlock` and set session = \"env:<NAME>\""))
    else if said.contains("more than one result") then
      Spi.Failure.Refused(Spi.Failure.Reason("the reference matches more than one item: use the item's id"))
    else if said.contains("not found") then Spi.Failure.NotFound
    else Spi.Failure.Refused(Spi.Failure.Reason("bw gave no value"))
