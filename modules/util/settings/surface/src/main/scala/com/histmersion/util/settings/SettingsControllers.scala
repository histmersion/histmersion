package com.histmersion.util.settings

import com.histmersion.api.settings.{Field, Page as WirePage}
import com.histmersion.domain.kernel.grant.Granted
import com.histmersion.domain.kernel.problem.Problems
import io.scalaland.chimney.dsl.*

final class SettingsControllers(settings: SettingsService):
  def page(prefix: Option[Field.Key])(using Granted.SettingsRead): Either[Problems, WirePage] =
    settings.page(prefix.map(_.transformInto[Setting.Key])).map(SettingsControllers.wire)

object SettingsControllers:
  def wire(page: Page): WirePage =
    val file = page.header.file
    WirePage(
      file = file.path.transformInto[Option[WirePage.Path]],
      exists = file.presence match
        case Page.File.Presence.Exists  => WirePage.Exists(true)
        case Page.File.Presence.Missing => WirePage.Exists(false)
      ,
      version = file.version.transformInto[WirePage.Version],
      sections = page.sections.map { section =>
        WirePage.Section(
          id = section.id.transformInto[Field.Section],
          doc = documented(section.doc),
          fields = section.readings.map(field)
        )
      },
      problems = Vector.empty,
      restartable = page.header.restart match
        case Page.Restart.Restartable => WirePage.Restartable(true)
        case Page.Restart.Manual      => WirePage.Restartable(false)
      ,
      setupDue = page.header.setup match
        case Page.Setup.Due  => WirePage.SetupDue(true)
        case Page.Setup.Done => WirePage.SetupDue(false)
    )

  def field(reading: Setting.Reading): Field =
    val setting = reading.setting
    Field(
      key = setting.key.transformInto[Field.Key],
      section = setting.section.transformInto[Field.Section],
      kind = kind(setting.kind),
      doc = documented(setting.doc),
      default = setting.default.transformInto[Option[Field.Value]],
      value = reading.inFile.transformInto[Option[Field.Value]],
      effective = reading.effective.transformInto[Option[Field.Value]],
      source = source(reading.source),
      envVar = setting.variable.transformInto[Option[Field.Variable]],
      restart = restart(setting.change),
      credential = setting.credential.zip(reading.credential).map(credential),
      locked = None,
      resolved = None
    )

  private def kind(kind: Setting.Kind): Field.Kind = kind match
    case Setting.Kind.Text   => Field.Kind.Text
    case Setting.Kind.Number => Field.Kind.Number
    case Setting.Kind.Flag   => Field.Kind.Flag
    case Setting.Kind.Items  => Field.Kind.Items
    case Setting.Kind.Any    => Field.Kind.Any

  private def source(source: Setting.Source): Field.Source = source match
    case Setting.Source.Default     => Field.Source.Default
    case Setting.Source.File        => Field.Source.File
    case Setting.Source.Environment => Field.Source.Environment

  private def credential(rule: Setting.Credential, disclosure: Setting.Disclosure): Field.Credential =
    Field.Credential(
      rule = credentialRule(rule),
      form = form(disclosure.form),
      shown = disclosure.shown.transformInto[Option[Field.Text]]
    )

  private def credentialRule(rule: Setting.Credential): Field.Credential.Rule = rule match
    case Setting.Credential.FromEnvironment => Field.Credential.Rule.FromEnvironment
    case Setting.Credential.Reference       => Field.Credential.Rule.Reference

  private def form(form: Setting.Form): Field.Credential.Form = form match
    case Setting.Form.Unset       => Field.Credential.Form.Unset
    case Setting.Form.Environment => Field.Credential.Form.Environment
    case Setting.Form.Vault       => Field.Credential.Form.Vault
    case Setting.Form.Literal     => Field.Credential.Form.Literal
    case Setting.Form.Plain       => Field.Credential.Form.Plain

  private def documented(doc: Option[Setting.Doc]): Field.Doc =
    doc.fold(Field.Doc(""))(_.transformInto[Field.Doc])

  def restart(change: Setting.Change): Option[Field.Restart] = change match
    case Setting.Change.Rebuilt         => None
    case Setting.Change.SetOnce(reason) => Some(sentence(reason))

  private def sentence(reason: Setting.Restart): Field.Restart = reason match
    case Setting.Restart.Listener       => Field.Restart("the listener is bound once")
    case Setting.Restart.RequestTimeout => Field.Restart("the listener's request timeout is set when it is bound")
    case Setting.Restart.ShutdownGrace  => Field.Restart("the listener's shutdown grace is set when it is bound")
    case Setting.Restart.OcrPool        => Field.Restart("the size of the OCR worker pool, started once")
    case Setting.Restart.LogQueue       => Field.Restart("the structured log's queue, sized once")
    case Setting.Restart.Access         =>
      Field.Restart("who is let in is checked against the bind addresses once, when the listener is bound")
    case Setting.Restart.AgentPool      => Field.Restart("the agent pool is started (or not) at startup")
    case Setting.Restart.AgentPoolSize  => Field.Restart("the size of the agent pool, started once")
    case Setting.Restart.LlmCalls       => Field.Restart("the LLM-call semaphore, sized once")
    case Setting.Restart.BundledRuntime => Field.Restart("the bundled PostgreSQL and converter are started once")
