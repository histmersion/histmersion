package com.histmersion.api.settings

import com.histmersion.api.kernel.Markdown
import com.histmersion.kernel.boundary.text.Show.shown

object SettingsMarkdown:
  def of[I, O](declared: SettingsOperations[I, O], answer: O): Markdown = declared match
    case SettingsOperations.Read          => Markdown.lines(page(answer))
    case SettingsOperations.Save          => Markdown.lines(written(answer))
    case SettingsOperations.Reload        => Markdown.lines(reloaded(answer))
    case SettingsOperations.RestartServer => Markdown.lines(Vector(answer.notice.shown))

  private def page(page: Page): Vector[String] =
    Vector(s"# Settings (${page.file.fold("no file")(_.shown)})") ++
      page.problems.map(problem => s"problem: ${problem.shown}") ++
      page.sections.flatMap(section => Vector("", s"## ${section.id.shown}") ++ section.fields.map(field))

  private def field(field: Field): String =
    val source = field.source match
      case Field.Source.Default     => "default"
      case Field.Source.File        => "file"
      case Field.Source.Environment => "environment"
    val locked = field.locked.fold("")(lock => s", locked: ${lock.shown}")
    s"- ${field.key.shown} = ${field.effective.fold("(unset)")(_.shown)} ($source$locked)"

  private def written(written: Written): Vector[String] =
    Vector(
      s"written to ${written.file.shown}",
      s"changed: ${Markdown.list(written.changed.map(_.shown), "nothing")}",
      s"unchanged: ${Markdown.list(written.unchanged.map(_.shown), "nothing")}"
    ) ++ written.backup.map(backup => s"backup: ${backup.shown}") ++
      written.restart.map(note => s"restart for ${note.key.shown}: ${note.why.shown}") ++
      written.warnings.map(warning => s"warning: ${warning.shown}") ++
      written.reload.toVector.flatMap(reloaded)

  private def reloaded(report: Written.ReloadReport): Vector[String] =
    Vector(
      s"reloaded: generation ${report.generation.shown}, published ${report.published.shown}",
      s"applied: ${Markdown.list(report.applied.map(_.shown), "nothing")}",
      s"restart for: ${Markdown.list(report.restartOnly.map(_.shown), "nothing")}",
      s"rebuilt: ${Markdown.list(report.rebuilt.map(_.shown), "nothing")}"
    ) ++ report.errors.map(line => s"error: ${line.shown}") ++ report.warnings.map(line => s"warning: ${line.shown}")
