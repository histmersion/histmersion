package com.histmersion
package config.edit

import org.ekrich.config.Config
import com.histmersion.lint.{atBoundary, movesTo, BoundaryKind, FeaturePlace}

@atBoundary(BoundaryKind.Config, "writes a changed setting into the user's config file text and moves it into place")
@movesTo(FeaturePlace.UtilSettings)
final class ConfigFileWriter(val file: SettingsFile, env: Config, schema: ConfigSchema):

  def read(): Either[SettingError, ConfigFileState] = file.read()

  def write(
      edits: List[SettingEdit],
      expected: Option[FileVersion],
      literalConsent: SettingPolicy.LiteralConsent
  ): Either[SettingError, WriteOutcome] =
    ConfigFileWriter.lock.synchronized {
      for
        notes <- SettingPolicy.all(edits, schema, literalConsent)
        current <- read()
        _ <- expected.filterNot(_ == current.version).map(SettingError.Changed(_, current.version)).toLeft(())
        edited <- ConfigTextEdit(
          current.text.getOrElse(ConfigFileWriter.NewFileHeader),
          current.parsed,
          current.here,
          edits
        )
        outcome <-
          if edited.changed.isEmpty then
            Right(WriteOutcome.of(file.shown, schema, env, current.version, edited, None, notes))
          else
            commit(current, edited, ConfigTextEdit.intended(edits)).map(bak =>
              WriteOutcome.of(
                file.shown,
                schema,
                env,
                FileVersion.of(Some(edited.text)),
                edited,
                bak,
                notes,
                created = WriteOutcome.Created(current.text.isEmpty)
              )
            )
      yield outcome
    }

  private def commit(
      current: ConfigFileState,
      edited: EditedText,
      intended: Map[SettingKey, Option[SettingValue]]
  ): Either[SettingError, Option[WriteOutcome.Backup]] =
    file.replace(edited.text, existed = SettingsFile.Existed(current.text.isDefined)) { staged =>
      for
        parsed <- staged.parsed.left.map(e => SettingError.Invalid(e.message))
        _ <- ConfigTextEdit.verify(parsed, staged.own, edited, intended)
        _ <- staged.load(env).left.map(SettingError.Invalid(_))
      yield ()
    }

object ConfigFileWriter:
  private val lock = new Object

  val NewFileHeader: ConfigFileState.Text =
    ConfigFileState.Text(
      """# Histmersion's settings. Settings in the web UI and `histmersion config set` change this file and keep
      |# everything else in it as it is: comments, order, and anything written by hand.
      |""".stripMargin
    )
