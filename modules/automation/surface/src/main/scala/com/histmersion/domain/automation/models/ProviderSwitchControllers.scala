package com.histmersion
package domain.automation.models

import api.automation.models.{ModelsInfo, ProvidersInfo}
import domain.kernel.grant.Granted
import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import kernel.Newtype
import kernel.boundary.text.Show.shown
import util.nonempty.NonEmptyVector
import util.runtime.Live

import io.github.iltotore.iron.constraint.any.Pure

import scala.caps.SharedCapability

final class ProviderSwitchControllers(
    settings: ModelSettingsService,
    defaults: Live[ModelSettings.Defaults],
    picker: ModelPicker,
    clients: ModelClients,
    switches: ProviderSwitchControllers.Switches
) extends SharedCapability:
  def standing: Either[Problems, ProvidersInfo] = current.map(ProviderSwitchControllers.wire(_, Vector.empty))

  def switched(asked: ProvidersInfo.Name, switch: ProvidersInfo.Switch)(using
      Granted.SettingsWrite,
      Granted.SettingsAdmin
  ): Either[Problems, ProvidersInfo] =
    val wanted =
      if switch.on == ProvidersInfo.On(literal = true) then ProviderStanding.State.On else ProviderStanding.State.Off
    for
      providers <- clients.providers
      provider <- providers
        .find(_.name == ModelRef.Provider.lift.carried(asked))
        .toRight(NonEmptyVector.one(ProviderSwitchControllers.Refused.UnknownProvider(asked)))
      _ <- switches.switched(provider.plugin, wanted)
      found <- current
    yield ProviderSwitchControllers.wire(
      found,
      Vector(
        ProviderSwitchControllers.Words.said(
          s"${asked.shown} switched ${if wanted == ProviderStanding.State.On then "on" else "off"}"
        )
      )
    )

  private def current: Either[Problems, ProviderStanding] =
    for
      saved <- settings.saved
      providers <- clients.providers
    yield ProviderStanding.of(
      providers,
      ProviderStanding.inUse.map(role =>
        role -> saved
          .chain(role, defaults.current)
          .value
          .flatMap(chain => picker.view(chain, saved.fallthroughOf(role, defaults.current).value))
          .map(_.choice)
      )
    )

object ProviderSwitchControllers:
  trait Switches extends SharedCapability:
    def switched(plugin: ModelClients.PluginName, state: ProviderStanding.State)(using
        Granted.SettingsWrite,
        Granted.SettingsAdmin
    ): Either[Problems, Unit]

  enum Refused extends KernelProblem derives CanEqual:
    case UnknownProvider(asked: ProvidersInfo.Name)

    def outcome: Outcome = Outcome.NotFound

  def wire(standing: ProviderStanding, changes: Vector[ProvidersInfo.Text]): ProvidersInfo =
    ProvidersInfo(
      noneUsable = Flags.of(standing.use == ProviderStanding.Use.NoneUsable),
      providers = standing.providers.map(entry =>
        ProvidersInfo.Provider(
          provider = ProvidersInfo.Name.lift.carried(entry.name),
          plugin = ProvidersInfo.Name.lift.carried(entry.plugin),
          title = ProvidersInfo.Text.lift.carried(entry.title),
          state = entry.state match
            case ProviderStanding.State.On  => ProvidersInfo.State.On
            case ProviderStanding.State.Off => ProvidersInfo.State.Off
        )
      ),
      roles = standing.roles.map(role =>
        ProvidersInfo.Role(
          role = ModelsInfo.Role.lift.carried(role.role.name),
          standing = role.state match
            case ProviderStanding.Role.State.Runs     => ProvidersInfo.Standing.Runs
            case ProviderStanding.Role.State.Waits    => ProvidersInfo.Standing.Waits
            case ProviderStanding.Role.State.Unusable => ProvidersInfo.Standing.Unusable
          ,
          model = role.model.map(ref => ModelsInfo.Model.lift.carried(ref.wire)),
          notReady = role.passed.map(passed =>
            val (reason, detail) = passed.why match
              case ProviderStanding.NotReady.Off(plugin) =>
                (ProvidersInfo.Reason.Off, Words.said(s"its provider's plugin ${plugin.shown} is switched off"))
              case ProviderStanding.NotReady.NotSignedIn =>
                (ProvidersInfo.Reason.NotSignedIn, Words.said("its command-line runtime is not signed in"))
              case ProviderStanding.NotReady.Unready(problems) =>
                (ProvidersInfo.Reason.NotReady, lines(problems, "not ready"))
              case ProviderStanding.NotReady.Exhausted(problems) =>
                (ProvidersInfo.Reason.Exhausted, lines(problems, "its allowance is spent for now"))
              case ProviderStanding.NotReady.PlanOnly =>
                (ProvidersInfo.Reason.PlanOnly, Words.said("only a plan may serve it and the plan is below its floor"))
            ProvidersInfo.NotReady(ModelsInfo.Model.lift.carried(passed.model.wire), reason, detail)
          )
        )
      ),
      changes = changes
    )

  private def lines(problems: Vector[KernelProblem], none: String): ProvidersInfo.Text =
    problems.headOption.fold(Words.said(none))(problem => ProvidersInfo.Text.lift.carried(ModelWording.line(problem)))

  private object Words extends Newtype[String, Pure]:
    private[ProviderSwitchControllers] def said(text: String): ProvidersInfo.Text =
      ProvidersInfo.Text.lift.carried(carry(text))

  private object Flags extends Newtype[Boolean, Pure]:
    private[ProviderSwitchControllers] def of(flag: Boolean): ProvidersInfo.NoneUsable =
      ProvidersInfo.NoneUsable.lift.carried(carry(flag))
