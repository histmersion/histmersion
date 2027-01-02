package com.histmersion
package server

import domain.automation.models.{ModelClients, ProviderStanding, ProviderSwitchControllers}
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import kernel.Newtype
import kernel.boundary.text.Show.shown
import util.nonempty.NonEmptyVector
import util.settings.{Reload, Setting, SettingsService, Write}

import io.github.iltotore.iron.constraint.any.Pure

final class ProviderSwitches(settings: SettingsService^) extends ProviderSwitchControllers.Switches:
  def switched(plugin: ModelClients.PluginName, state: ProviderStanding.State)(using
      Granted.SettingsWrite,
      Granted.SettingsAdmin
  ): Either[Problems, Unit] =
    val edit = Write.Edit.Set(ProviderSwitches.Text.key(plugin), ProviderSwitches.Text.value(state))
    settings
      .write(Write(NonEmptyVector.one(edit), expected = None, consent = Write.Consent.Withheld))
      .flatMap { written =>
        if written.changed.isEmpty then Right(())
        else
          settings.reload().result match
            case Reload.Result.Refused(problems)                            => Left(problems)
            case Reload.Result.Published(_, _, _) | Reload.Result.Unchanged => Right(())
      }

object ProviderSwitches:
  private object Text extends Newtype[String, Pure]:
    private[ProviderSwitches] def key(plugin: ModelClients.PluginName): Setting.Key =
      Setting.Key.lift.carried(carry(s"histmersion.plugins.${plugin.shown}.enabled"))
    private[ProviderSwitches] def value(state: ProviderStanding.State): Write.Typed = state match
      case ProviderStanding.State.On  => Write.Typed("true")
      case ProviderStanding.State.Off => Write.Typed("false")
