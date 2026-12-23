package com.histmersion
package util.settings

import api.settings.{
  Change,
  Field,
  Page as WirePage,
  Restart as WireRestart,
  Write as WireWrite,
  Written as WireWritten
}
import domain.kernel.grant.Granted
import domain.kernel.problem.{Problem as KernelProblem, Problems}
import operations.registry.Answers
import util.nonempty.NonEmptyVector

import io.scalaland.chimney.dsl.*

import scala.caps.SharedCapability

final class SettingsControllers(settings: SettingsService^, answers: Answers) extends SharedCapability:
  def page(prefix: Option[Field.Key])(using Granted.SettingsRead): Either[Problems, WirePage] =
    settings.page(prefix.map(_.transformInto[Setting.Key])).map(SettingsControllers.wire)

  def reach(request: WireWrite): Setting.Reach =
    if request.changes.map(SettingsControllers.edit).exists(_.key.reach == Setting.Reach.Administrative) then
      Setting.Reach.Administrative
    else Setting.Reach.Ordinary

  def write(request: WireWrite)(using Granted.SettingsWrite): Either[Problems, WireWritten] =
    written(request, _.ordinary)

  def administer(
      request: WireWrite
  )(using Granted.SettingsWrite, Granted.SettingsAdmin): Either[Problems, WireWritten] =
    val _ = summon[Granted.SettingsAdmin]
    written(request, Right(_))

  private def written(request: WireWrite, allowed: Write => Either[Problems, Write])(using
      Granted.SettingsWrite
  ): Either[Problems, WireWritten] =
    NonEmptyVector
      .from(request.changes.map(SettingsControllers.edit))
      .toRight(NonEmptyVector.one(Write.Problem.NothingToChange))
      .map(edits =>
        Write(
          edits,
          expected = request.version.transformInto[Option[Page.File.Version]],
          consent =
            if request.literalConsent == WireWrite.LiteralConsent(literal = true) then Write.Consent.Given
            else Write.Consent.Withheld
        )
      )
      .flatMap(allowed)
      .flatMap(settings.write)
      .map { written =>
        val reloaded =
          Option.when(request.reload == WireWrite.Reload(literal = true) && written.changed.nonEmpty)(settings.reload())
        SettingsControllers.written(written, reloaded.map(report))
      }

  def reload()(using Granted.SettingsWrite): Either[Problems, WireWritten.ReloadReport] =
    Right(report(settings.reload()))

  def restart()(using Granted.SettingsWrite): Either[Problems, WireRestart] =
    settings
      .restart()
      .map { case Restarter.Asked.Restarting =>
        WireRestart(
          accepted = WireRestart.Accepted(literal = true),
          notice = WireRestart.Notice(
            "The server is restarting. It is back in a few seconds; this page reconnects by itself."
          )
        )
      }

  private def report(report: Reload.Report): WireWritten.ReloadReport =
    val unchanged = WireWritten.ReloadReport(
      published = WireWritten.ReloadReport.Published(literal = false),
      generation = report.generation.transformInto[WireWritten.ReloadReport.Generation],
      applied = report.changes.applied.transformInto[Vector[Field.Key]],
      restartOnly = report.changes.restartOnly.transformInto[Vector[Field.Key]],
      rebuilt = Vector.empty,
      plugins = Vector.empty,
      draining = Vector.empty,
      errors = Vector.empty,
      warnings = Vector.empty,
      file = report.file.path.map(path => WireWritten.File.lift.carried(path))
    )
    report.result match
      case Reload.Result.Unchanged         => unchanged
      case Reload.Result.Refused(problems) =>
        WireWritten.ReloadReport(
          published = unchanged.published,
          generation = unchanged.generation,
          applied = unchanged.applied,
          restartOnly = unchanged.restartOnly,
          rebuilt = Vector.empty,
          plugins = Vector.empty,
          draining = Vector.empty,
          errors = problems.toVector.map(line),
          warnings = Vector.empty,
          file = unchanged.file
        )
      case Reload.Result.Published(rebuilt, draining, notes) =>
        WireWritten.ReloadReport(
          published = WireWritten.ReloadReport.Published(literal = true),
          generation = unchanged.generation,
          applied = unchanged.applied,
          restartOnly = unchanged.restartOnly,
          rebuilt = rebuilt.transformInto[Vector[WireWritten.ReloadReport.Part]],
          plugins = Vector.empty,
          draining = draining.transformInto[Vector[WireWritten.ReloadReport.Part]],
          errors = Vector.empty,
          warnings = notes.map(line),
          file = unchanged.file
        )

  private def line(problem: KernelProblem): WireWritten.ReloadReport.Line =
    WireWritten.ReloadReport.Line.lift.carried(answers.wire(problem).text)

object SettingsControllers:
  private def edit(change: Change): Write.Edit =
    val key = change.key.transformInto[Setting.Key]
    change.value.fold(Write.Edit.Unset(key))(value => Write.Edit.Set(key, Write.Typed.lift.carried(value)))

  def written(written: Write.Written, reloaded: Option[WireWritten.ReloadReport]): WireWritten =
    WireWritten(
      file = written.file.path.fold(WireWritten.File("histmersion.conf"))(WireWritten.File.lift.carried(_)),
      changed = written.changed.transformInto[Vector[Field.Key]],
      unchanged = written.unchanged.transformInto[Vector[Field.Key]],
      backup = written.backup.transformInto[Option[WireWritten.Backup]],
      version = written.file.version.transformInto[WirePage.Version],
      created = written.created match
        case Write.Created.Created => WireWritten.Created(literal = true)
        case Write.Created.Updated => WireWritten.Created(literal = false)
      ,
      restart = written.restarts.map(restarted =>
        WireWritten.RestartNote(restarted.key.transformInto[Field.Key], sentence(restarted.reason))
      ),
      warnings = written.notes.map(warning),
      reload = reloaded,
      restartable = written.restart match
        case Page.Restart.Restartable => WirePage.Restartable(literal = true)
        case Page.Restart.Manual      => WirePage.Restartable(literal = false)
    )

  private def warning(note: Write.Note): WireWritten.Warning = note match
    case Write.Note.LiteralKept(_) =>
      WireWritten.Warning("a key is written in the file itself (value:): anyone who can read the file can read it")
    case Write.Note.Shadowed(_, _) =>
      WireWritten.Warning("an environment variable also sets a changed setting, and wins over the file while it is set")

  def wire(page: Page): WirePage =
    val file = page.header.file
    WirePage(
      file = file.path.transformInto[Option[WirePage.Path]],
      exists = file.presence match
        case Page.File.Presence.Exists  => WirePage.Exists(literal = true)
        case Page.File.Presence.Missing => WirePage.Exists(literal = false)
      ,
      version = file.version.transformInto[WirePage.Version],
      sections = page.sections.map { section =>
        WirePage.Section(
          id = section.id.transformInto[Field.Section],
          doc = documented(section.doc),
          fields = section.readings.map(field)
        )
      },
      problems = file.unknown.map(unknown => WirePage.Problem.lift.carried(unknown.sentence)),
      restartable = page.header.restart match
        case Page.Restart.Restartable => WirePage.Restartable(literal = true)
        case Page.Restart.Manual      => WirePage.Restartable(literal = false)
      ,
      setupDue = page.header.setup match
        case Page.Setup.Due  => WirePage.SetupDue(literal = true)
        case Page.Setup.Done => WirePage.SetupDue(literal = false)
    )

  def field(reading: Setting.Reading): Field =
    val setting = reading.setting
    Field(
      key = setting.key.transformInto[Field.Key],
      section = setting.section.transformInto[Field.Section],
      kind = kind(setting.kind),
      doc = documented(setting.doc),
      default = setting.default.map(_.redacted).transformInto[Option[Field.Value]],
      value = reading.inFile.map(_.redacted).transformInto[Option[Field.Value]],
      effective = reading.effective.map(_.redacted).transformInto[Option[Field.Value]],
      source = source(reading.source),
      envVar = setting.variable.transformInto[Option[Field.Variable]],
      restart = restart(setting.change),
      credential = setting.credential.zip(reading.credential).map(credential),
      locked = reading.lock.map(locked),
      resolved = None
    )

  private def locked(lock: Setting.Lock): Field.Lock = lock match
    case Setting.Lock.Substituted =>
      Field.Lock("written with a substitution in the settings file; change it there by hand")
    case Setting.Lock.Included(_) =>
      Field.Lock("written in a file the settings file includes; change it there by hand")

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

  def sentence(reason: Setting.Restart): Field.Restart = reason match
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
    case Setting.Restart.Outbound       => Field.Restart("the outbound HTTP client is opened once")
    case Setting.Restart.DatasetCredits => Field.Restart("the dataset credits are read at startup")
