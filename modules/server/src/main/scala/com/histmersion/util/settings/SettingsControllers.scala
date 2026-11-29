package com.histmersion
package util.settings

import com.histmersion.util.problem.Problem
import io.scalaland.chimney.dsl.*
import com.histmersion.api.settings.{ConfigEdit, ReloadReport}
import com.histmersion.config.edit.*
import com.histmersion.api.Api
import com.histmersion.lint.{tolerated, LintRule}

final class SettingsControllers(
    settings: SettingsService,
    restarts: RestartService,
    reload: () => ReloadReport,
    knownKeys: () => List[SettingsService.ConfigPath] = () => Nil
):

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(
    LintRule.G44Conversion,
    "pending G44 (a controller hands the wire value to the domain's parse, not .value)"
  )
  @tolerated(LintRule.UnnamedBoolean, "pending ADR 0027 (a Boolean argument is passed by name)")
  def page(prefix: Option[SettingsService.ConfigPath]): Either[Api.Error, ConfigEdit.Page] =
    for
      p <- prefix
        .map(_.value.trim)
        .filter(_.nonEmpty)
        .fold[Either[Problem, Option[SettingKey]]](Right(None))(raw =>
          SettingKey.parse(SettingKey.ParseRaw(raw)).map(Some(_))
        )
        .left
        .map(why => Api.Error(why))
      snap <- settings
        .read(p, knownKeys().flatMap(k => SettingKey.parse(SettingKey.ParseRaw(k.value)).toOption))
        .left
        .map(SettingsViews.error)
    yield SettingsViews.page(snap, restarts.available)

  def write(w: ConfigEdit.Write): Either[Api.Error, ConfigEdit.Written] = writeChecked(w, _ => Right(()))

  def writeByAgent(w: ConfigEdit.Write): Either[Api.Error, ConfigEdit.Written] =
    writeChecked(
      w,
      edits =>
        Either.cond(
          !edits.exists(_.key.personHeld),
          (),
          Api.Error(Problem.Refused.Policy(Problem.Refused.Rule.PersonHeldSetting))
        )
    )

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(
    LintRule.G44Conversion,
    "pending G44 (a controller hands the wire value to the domain's parse, not .value)"
  )
  @tolerated(LintRule.UnnamedBoolean, "pending ADR 0027 (a Boolean argument is passed by name)")
  private def writeChecked(
      w: ConfigEdit.Write,
      allowed: List[SettingEdit] => Either[Api.Error, Unit]
  ): Either[Api.Error, ConfigEdit.Written] =
    for
      edits <- SettingEdit
        .parseAll(
          w.changes.map(c => SettingKey.ParseRaw(c.key.value) -> c.value.map(v => SettingValue.Typed(v.value))),
          settings.schema
        )
        .left
        .map(SettingsViews.error)
      _ <- allowed(edits)
      version <- w.version
        .map(_.value.trim)
        .filter(_.nonEmpty)
        .fold[Either[Api.Error, Option[FileVersion]]](Right(None))(v =>
          FileVersion
            .parse(v)
            .map(Some(_))
            .left
            .map(ps => Api.Error(ps.at(Problem.Field("version"))))
        )
      outcome <- settings
        .write(edits, version, SettingPolicy.LiteralConsent(w.literalConsent.consented))
        .left
        .map(SettingsViews.error)
    yield
      val reloaded = Option.when(w.reload.reload && outcome.wrote)(reload())
      SettingsViews.written(outcome, reloaded, restarts.available)

  @tolerated(
    LintRule.G44Conversion,
    "pending G44 (a controller hands the wire value to the domain's parse, not .value)"
  )
  def restart(): Either[Api.Error, ConfigEdit.Restart] =
    restarts
      .restart()
      .fold(
        why => Left(Api.Error(why, Some(Api.Error.Code(ConfigEdit.CodeUnavailable)))),
        msg => Right(ConfigEdit.Restart(accepted = ConfigEdit.Restart.Accepted.Accepted, msg))
      )

  def setupDue: Boolean = settings.setupDue
