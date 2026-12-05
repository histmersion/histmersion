package com.histmersion.api.settings.instance

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import com.histmersion.api.kernel.Markdown
import com.histmersion.api.kernel.operation.Command
import com.histmersion.kernel.boundary.text.Show.shown

object InstanceMarkdown:
  def of[I, O](declared: InstanceOperations[I, O], answer: O): Markdown = declared match
    case InstanceOperations.Version  => Markdown.lines(version(answer))
    case InstanceOperations.Health   => Markdown.lines(health(answer))
    case InstanceOperations.Session  => Markdown.lines(session(answer))
    case InstanceOperations.About    => Markdown.lines(about(answer))
    case InstanceOperations.Config   => Markdown.lines(Vector(writeToString[UiConfig](answer)))
    case InstanceOperations.Commands => Markdown.lines(commands(answer))

  private def version(info: Info): Vector[String] = Vector(s"server ${info.name.shown} ${info.version.shown}")

  private def health(health: Health): Vector[String] =
    val status = health.status match
      case Health.Status.Ok       => "ok"
      case Health.Status.Degraded => "degraded"
    val database = health.db match
      case Health.Database.Ok          => "ok"
      case Health.Database.Unreachable => "unreachable"
    s"$status · db $database · schema ${health.schemaVersion.fold("?")(_.shown)}" +:
      health.warnings.map(warning => s"warning: ${warning.shown}")

  private def session(session: Session): Vector[String] =
    val principal = session.principal match
      case Session.Principal.Local     => "local"
      case Session.Principal.Person    => "person"
      case Session.Principal.Anonymous => "anonymous"
    Vector(
      s"acting as: $principal",
      s"permissions: ${Markdown.list(session.permissions.map(_.shown), "none")}",
      s"operations: ${Markdown.list(session.operations.map(_.shown), "none")}"
    )

  private def about(about: About): Vector[String] =
    val build = about.build
    val jobs = about.jobs
    Vector(
      s"# ${about.name.shown} ${build.version.shown}",
      "",
      s"- commit: ${build.gitCommit.fold("unknown")(_.shown)}",
      s"- commit date: ${build.commitDate.fold("unknown")(_.shown)}",
      s"- licence: ${build.licence.fold("unknown")(_.shown)}",
      s"- source: ${build.sourceUrl.fold("unknown")(_.shown)}",
      s"- schema version: ${about.health.schemaVersion.fold("unknown")(_.shown)}",
      s"- health: ${health(about.health).mkString("; ")}",
      s"- jobs: ${jobs.queued.shown} queued · ${jobs.running.shown} running · ${jobs.done.shown} done · " +
        s"${jobs.failed.shown} failed",
      s"- config file: ${about.configFile.path.fold("none")(_.shown)}"
    ) ++ (if about.problems.isEmpty then Vector.empty
          else Vector("", "Problems:") ++ about.problems.map(problem => s"- ${problem.shown}"))

  private def commands(listing: Command.Listing): Vector[String] =
    listing.commands.map(command => s"${command.words.map(_.shown).mkString(" ")} — ${command.summary.shown}")
