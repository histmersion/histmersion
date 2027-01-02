package com.histmersion
package server

import api.kernel.problem.Problem as WireProblem
import domain.kernel.principal.Principal
import domain.kernel.problem.Problem
import domain.kernel.time.Period
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.Undeclared
import kernel.boundary.text.Show.shown
import operations.grant.Grant
import operations.registry.{Answers, RequestedCreator, Undecodable}
import plugin.api.Plugin
import util.basemap.{Basemap, BasemapAnswers}
import util.data.backup.{Backup, BackupControllers, LiveArchives, LiveRestore, Restore, StoredArchives}
import util.data.checks.CheckPlan
import util.data.exchange.{
  Bundle,
  BundleAnswers,
  History,
  MergeAnswers,
  MergeApply,
  MergeControllers,
  MergeEncoding,
  PlanQuestions,
  Resolution,
  Session
}
import util.data.maintenance.{Maintenance, Permit}
import util.database.{DatabaseProblem, Replacement, Statement}
import util.identity.Origin
import util.jobs.{Job, JobsAnswers, MergeApplyRuns}
import util.log.{LogAnswers, LogProblem}
import util.plugins.PluginSet
import util.plugins.RelinkRecord
import util.plugins.guard.PluginCall
import util.runtime.Graph
import util.runtime.Request
import util.settings.{Access, Restarter, Setting, Write}
import util.storage.{Location, StorageProblem}
import sttp.tapir.{Codec, CodecFormat, DecodeResult}

final class UtilAnswers extends Answers:
  def wire(problem: Problem): WireProblem = problem match
    case PluginCall.Problem.Failed(_, Plugin.Failure.Unreadable(reason)) =>
      UtilAnswers.entry(WireProblem.Group("plugin"), WireProblem.Case("Unreadable"), UtilAnswers.text(reason.plain))
    case PluginCall.Problem.Failed(_, Plugin.Failure.Refused(reason)) =>
      UtilAnswers.entry(WireProblem.Group("plugin"), WireProblem.Case("Refused"), UtilAnswers.text(reason.plain))
    case PluginCall.Problem.Failed(_, Plugin.Failure.Invalid(field)) =>
      UtilAnswers.entry(
        WireProblem.Group("plugin"),
        WireProblem.Case("Invalid"),
        UtilAnswers.text(s"the plugin refused the value of ${field.plain}: give a valid ${field.plain}")
      )
    case Grant.Problem.NotPermitted(Principal.Anonymous, _) =>
      UtilAnswers.entry(
        WireProblem.Group("access"),
        WireProblem.Case("KeyRequired"),
        WireProblem.Text("this is not public: send the API key, or open a session with it")
      )
    case Grant.Problem.NotPermitted(_, _) =>
      UtilAnswers.entry(
        WireProblem.Group("grant"),
        WireProblem.Case("NotPermitted"),
        WireProblem.Text("the request is not permitted to do this")
      )
    case Undecodable(input, failure)                 => UtilAnswers.undecodable(input, failure)
    case refused: Backup.Refused                     => UtilAnswers.backup(refused)
    case refused: Bundle.Refused                     => BundleAnswers.wire(refused)
    case refused: MergeApply.Refused                 => MergeAnswers.wire(refused)
    case refused: MergeApplyRuns.Refused             => JobsAnswers.wire(refused)
    case refused: History.Refused                    => MergeAnswers.wire(refused)
    case refused: Session.Refused                    => MergeAnswers.wire(refused)
    case refused: MergeControllers.Refused           => MergeAnswers.wire(refused)
    case refused: Resolution.Refused                 => MergeAnswers.wire(refused)
    case refused: PlanQuestions.Refused              => MergeAnswers.wire(refused)
    case refused: MergeEncoding.Historical.Unexposed => MergeAnswers.wire(refused)
    case Origin.Problem.ConcurrentLabel              =>
      UtilAnswers.entry(
        WireProblem.Group("instance"),
        WireProblem.Case("ConcurrentLabel"),
        WireProblem.Text("the instance label changed; read it before trying again")
      )
    case Origin.Problem.Unset =>
      UtilAnswers.entry(
        WireProblem.Group("instance"),
        WireProblem.Case("Unset"),
        WireProblem.Text("the instance identity is not recorded")
      )
    case Request.Refused.Closed =>
      UtilAnswers.entry(
        WireProblem.Group("http"),
        WireProblem.Case("Closed"),
        WireProblem.Text("the incoming request is closed")
      )
    case Request.Refused.Disconnected =>
      UtilAnswers.entry(
        WireProblem.Group("http"),
        WireProblem.Case("Disconnected"),
        WireProblem.Text("the incoming request disconnected")
      )
    case refused: Maintenance.Refused => UtilAnswers.maintenance(refused)
    case Permit.Refused.Busy          =>
      UtilAnswers.entry(
        WireProblem.Group("maintenance"),
        WireProblem.Case("Busy"),
        WireProblem.Text("another backup or maintenance operation holds the exclusive permit")
      )
    case Restore.Notice(line) =>
      UtilAnswers.entry(
        WireProblem.Group("restore"),
        WireProblem.Case("Warning"),
        WireProblem.Text.lift.carried(line)
      )
    case Permit.Refused.Reused | Restore.Refused.Reused =>
      UtilAnswers.entry(
        WireProblem.Group("maintenance"),
        WireProblem.Case("Reused"),
        WireProblem.Text("this prepared operation has already completed or was cancelled")
      )
    case Restore.Refused.Changed(_) =>
      UtilAnswers.entry(
        WireProblem.Group("restore"),
        WireProblem.Case("Changed"),
        WireProblem.Text("the archive changed after validation; restore did not start")
      )
    case Restore.Refused.ToolFailed(_) =>
      UtilAnswers.entry(
        WireProblem.Group("restore"),
        WireProblem.Case("ToolFailed"),
        WireProblem.Text("pg_restore failed; inspect the database and recovery problems before retrying")
      )
    case Restore.Refused.Failed(_, errors) =>
      UtilAnswers.entry(
        WireProblem.Group("restore"),
        WireProblem.Case("Failed"),
        UtilAnswers.text(
          s"pg_restore could not load the archive completely; the live database is unchanged: ${errors.mkString(" | ")}"
        )
      )
    case Restore.Kept(replaced) =>
      UtilAnswers.entry(
        WireProblem.Group("restore"),
        WireProblem.Case("Kept"),
        UtilAnswers.text(
          s"the database this restore replaced is kept as '$replaced' until the next restore drops it; to free its space sooner, once the restored data looks right, run DROP DATABASE \"$replaced\" in psql connected to another database of the same server"
        )
      )
    case Replacement.Refused.UnsupportedName =>
      UtilAnswers.entry(
        WireProblem.Group("restore"),
        WireProblem.Case("UnsupportedName"),
        WireProblem.Text("restore needs a database name of letters, digits and underscores")
      )
    case Replacement.Refused.Occupied(name) =>
      UtilAnswers.entry(
        WireProblem.Group("restore"),
        WireProblem.Case("Occupied"),
        UtilAnswers.text(s"a database named '$name' exists and was not made by a restore; rename or drop it first")
      )
    case Replacement.Refused.Incomplete(missing) =>
      UtilAnswers.entry(
        WireProblem.Group("restore"),
        WireProblem.Case("Incomplete"),
        UtilAnswers.text(
          s"the restored copy lacks objects the archive lists; the live database is unchanged: ${missing.mkString(", ")}"
        )
      )
    case Replacement.Refused.SchemaAhead(found, known) =>
      UtilAnswers.entry(
        WireProblem.Group("restore"),
        WireProblem.Case("SchemaAhead"),
        UtilAnswers.text(
          s"the archive's schema $found is newer than this app's $known; the live database is unchanged"
        )
      )
    case DatabaseProblem.SchemaBehind(found, required) =>
      UtilAnswers.entry(
        WireProblem.Group("database"),
        WireProblem.Case("SchemaBehind"),
        UtilAnswers.text(
          s"the schema $found is older than $required, the oldest this app reads"
        )
      )
    case LiveRestore.Refused.ToolMissing =>
      UtilAnswers.entry(
        WireProblem.Group("restore"),
        WireProblem.Case("ToolMissing"),
        WireProblem.Text("pg_restore was not found in the configured tool directory or search path")
      )
    case LiveRestore.Refused.Timeout =>
      UtilAnswers.entry(
        WireProblem.Group("restore"),
        WireProblem.Case("Timeout"),
        WireProblem.Text("the restore deadline must be positive")
      )
    case DatabaseProblem.Quiescing =>
      UtilAnswers.entry(
        WireProblem.Group("maintenance"),
        WireProblem.Case("Quiescing"),
        WireProblem.Text("the database is draining for maintenance; try again after it resumes")
      )
    case DatabaseProblem.Fenced =>
      UtilAnswers.entry(
        WireProblem.Group("maintenance"),
        WireProblem.Case("Fenced"),
        WireProblem.Text("this worker belongs to the database state before maintenance and cannot write")
      )
    case DatabaseProblem.WritesInFlight(_) =>
      UtilAnswers.entry(
        WireProblem.Group("maintenance"),
        WireProblem.Case("WritesInFlight"),
        WireProblem.Text("the drain deadline expired; restore did not start and database admission resumed")
      )
    case BackupControllers.Problem.NoBackup =>
      UtilAnswers.entry(
        WireProblem.Group("backup"),
        WireProblem.Case("NoBackup"),
        WireProblem.Text("no backup has run since the server started")
      )
    case LiveArchives.Refused.ToolMissing =>
      UtilAnswers.entry(
        WireProblem.Group("backup"),
        WireProblem.Case("ToolMissing"),
        WireProblem.Text("pg_dump was not found in the configured tool directory or search path")
      )
    case LiveArchives.Refused.Timeout =>
      UtilAnswers.entry(
        WireProblem.Group("backup"),
        WireProblem.Case("Timeout"),
        WireProblem.Text("the backup deadline must be positive")
      )
    case StoredArchives.Failed(_, _) =>
      UtilAnswers.entry(
        WireProblem.Group("backup"),
        WireProblem.Case("ToolFailed"),
        WireProblem.Text("pg_dump failed; no archive was published or pruned")
      )
    case access: Access.Problem      => UtilAnswers.access(access)
    case setting: Setting.Problem    => UtilAnswers.setting(setting)
    case write: Write.Problem        => UtilAnswers.write(write)
    case Restarter.Problem.NoService =>
      UtilAnswers.entry(
        WireProblem.Group("settings"),
        WireProblem.Case("NoService"),
        WireProblem.Text("this server runs under no service that would start it again; restart it by hand")
      )
    case Graph.Problem.Closed =>
      UtilAnswers.entry(
        WireProblem.Group("server"),
        WireProblem.Case("Closed"),
        WireProblem.Text("the server is stopping and takes no new settings")
      )
    case period: Period.Problem                     => UtilAnswers.period(period)
    case creator: RequestedCreator.Problem          => RequestedCreator.wire(creator)
    case statement: Statement.Problem               => UtilAnswers.statement(statement)
    case DatabaseProblem.QueryRoleUnavailable(_, _) =>
      UtilAnswers.entry(
        WireProblem.Group("query"),
        WireProblem.Case("RoleUnavailable"),
        WireProblem.Text("the read-only query role is unavailable or incompletely provisioned")
      )
    case DatabaseProblem.Unreadable(table, column) =>
      UtilAnswers.entry(
        WireProblem.Group("database"),
        WireProblem.Case("Unreadable"),
        Sentence.unreadable(table, column)
      )
    case DatabaseProblem.UncorrectedSpan(table, column) =>
      UtilAnswers.entry(
        WireProblem.Group("database"),
        WireProblem.Case("UncorrectedSpan"),
        Sentence.uncorrected(table, column)
      )
    case lint: CheckPlan.Problem                            => UtilAnswers.lint(lint)
    case StorageProblem.Absent(Location.CorpusFolder, root) =>
      UtilAnswers.entry(
        WireProblem.Group("storage"),
        WireProblem.Case("Absent"),
        UtilAnswers.text(s"not a directory on the server: ${root.shown}")
      )
    case StorageProblem.Missing(Location.CorpusFolder, key) =>
      UtilAnswers.entry(
        WireProblem.Group("storage"),
        WireProblem.Case("Missing"),
        UtilAnswers.text(s"not on the server: ${key.shown}")
      )
    case StorageProblem.NotADirectory(Location.CorpusFolder, key) =>
      UtilAnswers.entry(
        WireProblem.Group("storage"),
        WireProblem.Case("NotADirectory"),
        UtilAnswers.text(s"not a directory on the server: ${key.shown}")
      )
    case basemap: Basemap.Problem                    => BasemapAnswers.wire(basemap)
    case job: Job.Problem                            => JobsAnswers.wire(job)
    case control: Job.Control.Problem                => JobsAnswers.wire(control)
    case logged: LogProblem                          => LogAnswers.wire(logged)
    case PluginSet.Problem.UnclaimedSettings(plugin) =>
      UtilAnswers.entry(
        WireProblem.Group("plugin"),
        WireProblem.Case("UnclaimedSettings"),
        UtilAnswers.text(
          s"settings for `${plugin.plain}`, a plugin that is not installed: ignored; remove or rename the block"
        )
      )
    case PluginSet.Problem.NotInstalled(plugin) =>
      UtilAnswers.entry(
        WireProblem.Group("plugin"),
        WireProblem.Case("NotInstalled"),
        UtilAnswers.text(s"`${plugin.plain}` is not installed")
      )
    case PluginSet.Problem.Unapproved(plugin, digest) =>
      UtilAnswers.entry(
        WireProblem.Group("plugins"),
        WireProblem.Case("Unapproved"),
        UtilAnswers.text(
          s"the grants of ${plugin.shown} (sha256:${digest.shown}) are not approved: " +
            s"run `histmersion plugin approve ${plugin.shown}`"
        )
      )
    case PluginSet.Problem.Unpassable(plugin, key, variable) =>
      UtilAnswers.entry(
        WireProblem.Group("plugins"),
        WireProblem.Case("Unpassable"),
        UtilAnswers.text(
          s"${plugin.shown}'s ${key.shown} names the variable ${variable.shown}, which is no plugin secret: " +
            "name a HISTMERSION_PLUGIN_SECRET_ variable, or list it in plugin-host.secret-variables"
        )
      )
    case RelinkRecord.Problem.Unreadable =>
      UtilAnswers.entry(
        WireProblem.Group("plugins"),
        WireProblem.Case("UnreadableRecord"),
        WireProblem.Text(
          "bin/histmersion-server.plugin-set.json is not a plugin-set record: relink with `histmersion plugin rebuild`"
        )
      )
    case _ => ServerLog.unclassified

object UtilAnswers:
  private def maintenance(problem: Maintenance.Refused): WireProblem =
    val (name, message) = problem match
      case Maintenance.Refused.Guarded(_) =>
        (WireProblem.Case("Guarded"), WireProblem.Text("the database contains sources; pass force to replace them"))
      case Maintenance.Refused.UnknownTable(_) =>
        (
          WireProblem.Case("UnknownTable"),
          WireProblem.Text("vacuum accepts only registered tables that exist in the database")
        )
      case Maintenance.Refused.ReindexUnavailable =>
        (WireProblem.Case("ReindexUnavailable"), WireProblem.Text("the source reindex owner is unavailable"))
      case Maintenance.Refused.EmptyTables =>
        (WireProblem.Case("EmptyTables"), WireProblem.Text("vacuum needs at least one registered table"))
      case Maintenance.Refused.Stopped =>
        (WireProblem.Case("Stopped"), WireProblem.Text("the maintenance worker has stopped taking jobs"))
    entry(WireProblem.Group("maintenance"), name, message)

  private def backup(problem: Backup.Refused): WireProblem =
    val (name, message) = problem match
      case Backup.Refused.Busy        => (WireProblem.Case("Busy"), WireProblem.Text("a backup is still running"))
      case Backup.Refused.Interrupted =>
        (WireProblem.Case("Interrupted"), WireProblem.Text("the backup was interrupted"))
      case Backup.Refused.InvalidFile =>
        (WireProblem.Case("InvalidFile"), WireProblem.Text("the archive filename is invalid"))
      case Backup.Refused.Missing(_) =>
        (WireProblem.Case("Missing"), WireProblem.Text("the backup archive was not found"))
      case Backup.Refused.InvalidArchive(_) =>
        (WireProblem.Case("InvalidArchive"), WireProblem.Text("the backup archive is invalid"))
    entry(WireProblem.Group("backup"), name, message)

  private[server] def text(raw: String): WireProblem.Text =
    summon[Codec[String, WireProblem.Text, CodecFormat.TextPlain]].decode(raw) match
      case DecodeResult.Value(found) => found
      case _                         => WireProblem.Text("unreadable")

  private[server] def entry(
      group: WireProblem.Group,
      problemCase: WireProblem.Case,
      text: WireProblem.Text
  ): WireProblem =
    WireProblem(group, problemCase, text)

  private[server] def undecodable(input: Undecodable.Input, failure: Undecodable.Failure): WireProblem =
    val problemCase = failure match
      case Undecodable.Failure.Missing         => WireProblem.Case("Missing")
      case Undecodable.Failure.Repeated(_)     => WireProblem.Case("Repeated")
      case Undecodable.Failure.Unknown(_, _)   => WireProblem.Case("Unknown")
      case Undecodable.Failure.Unreadable(_)   => WireProblem.Case("Unreadable")
      case Undecodable.Failure.Unparsable(_)   => WireProblem.Case("Unparsable")
      case Undecodable.Failure.Below(_, _)     => WireProblem.Case("OutOfRange")
      case Undecodable.Failure.Above(_, _)     => WireProblem.Case("OutOfRange")
      case Undecodable.Failure.Malformed(_, _) => WireProblem.Case("Malformed")
      case Undecodable.Failure.Stray(found)    =>
        found.placement match
          case Undeclared.Placement.Misplaced => WireProblem.Case("Misplaced")
          case Undeclared.Placement.Unknown   => WireProblem.Case("Undeclared")
      case Undecodable.Failure.Unasked(_) => WireProblem.Case("UnknownParameter")
    WireProblem(
      WireProblem.Group("request"),
      problemCase,
      Sentence.undecodable(input, failure),
      Sentence.pointers(failure)
    )

  private def access(problem: Access.Problem): WireProblem =
    val group = WireProblem.Group("access")
    problem match
      case Access.Problem.RefusedNetwork =>
        entry(group, WireProblem.Case("RefusedNetwork"), WireProblem.Text("requests from this network are refused"))
      case Access.Problem.UndeclaredProxy =>
        entry(
          group,
          WireProblem.Case("UndeclaredProxy"),
          WireProblem.Text("the request came through a proxy from a network no proxy-networks setting declares")
        )
      case Access.Problem.MissingHost =>
        entry(group, WireProblem.Case("MissingHost"), WireProblem.Text("the request names no host in a Host header"))
      case Access.Problem.UnknownHost =>
        entry(group, WireProblem.Case("UnknownHost"), WireProblem.Text("the Host header names no host of this server"))
      case Access.Problem.ForeignOrigin =>
        entry(
          group,
          WireProblem.Case("ForeignOrigin"),
          WireProblem.Text("a change from another site's page is refused")
        )
      case Access.Problem.KeyRequired =>
        entry(group, WireProblem.Case("KeyRequired"), WireProblem.Text("this request needs the API key"))
      case Access.Problem.WrongKey =>
        entry(group, WireProblem.Case("WrongKey"), WireProblem.Text("the API key is not this server's"))
      case Access.Problem.StaleSession =>
        entry(
          group,
          WireProblem.Case("StaleSession"),
          WireProblem.Text("the page's session is from before the server restarted: reload the page")
        )
      case Access.Problem.ForgedRequest =>
        entry(
          group,
          WireProblem.Case("ForgedRequest"),
          WireProblem.Text("a change carrying the page's session must carry its token too")
        )

  private def write(problem: Write.Problem): WireProblem =
    val group = WireProblem.Group("settings")
    problem match
      case Write.Problem.NothingToChange =>
        entry(group, WireProblem.Case("NothingToChange"), WireProblem.Text("the request names no setting to change"))
      case Write.Problem.Unknown(_) =>
        entry(group, WireProblem.Case("Unknown"), WireProblem.Text("no setting has this key"))
      case Write.Problem.WrongKind(_, _) =>
        entry(group, WireProblem.Case("WrongKind"), WireProblem.Text("the value is not of its setting's kind"))
      case Write.Problem.OnlyFromEnvironment(_, _) =>
        entry(
          group,
          WireProblem.Case("OnlyFromEnvironment"),
          WireProblem.Text("this credential is read from its environment variable, never from the file")
        )
      case Write.Problem.NotAReference(_) =>
        entry(
          group,
          WireProblem.Case("NotAReference"),
          WireProblem.Text("a credential in the file is a reference: env:NAME, <vault>:<name> or value:<key>")
        )
      case Write.Problem.LiteralWithheld(_) =>
        entry(
          group,
          WireProblem.Case("LiteralWithheld"),
          WireProblem.Text("writing the key itself into the file needs the literal consent")
        )
      case Write.Problem.Changed(_, _) =>
        entry(
          group,
          WireProblem.Case("Changed"),
          WireProblem.Text("the settings file changed since it was read; read it again")
        )
      case Write.Problem.Substituted(_) =>
        entry(
          group,
          WireProblem.Case("Substituted"),
          WireProblem.Text("the setting is written with a substitution or an include; change it in the file by hand")
        )
      case Write.Problem.Included(_, _) =>
        entry(
          group,
          WireProblem.Case("Included"),
          WireProblem.Text("the setting is written in a file the settings file includes; change it there by hand")
        )
      case Write.Problem.NotReadBack(_) =>
        entry(
          group,
          WireProblem.Case("NotReadBack"),
          WireProblem.Text("the edited file does not read back as the change asked")
        )
      case Write.Problem.Administrative(_) =>
        entry(
          group,
          WireProblem.Case("Administrative"),
          WireProblem.Text(
            "this setting runs programs, opens the network or holds a secret: changing it needs settings.admin"
          )
        )

  private def statement(problem: Statement.Problem): WireProblem =
    val problemCase = problem match
      case Statement.Problem.Empty       => WireProblem.Case("Empty")
      case Statement.Problem.Several(_)  => WireProblem.Case("Several")
      case Statement.Problem.Controls(_) => WireProblem.Case("Controls")
      case Statement.Problem.Failed(_)   => WireProblem.Case("Failed")
      case Statement.Problem.Unrecorded  => WireProblem.Case("Unrecorded")
    entry(WireProblem.Group("query"), problemCase, WireProblem.Text.lift.carried(problem.sentence))

  private def period(problem: Period.Problem): WireProblem = problem match
    case Period.Problem.EndsBeforeStart(_, _) =>
      entry(
        WireProblem.Group("period"),
        WireProblem.Case("EndsBeforeStart"),
        WireProblem.Text("the period ends before it starts")
      )

  private def setting(problem: Setting.Problem): WireProblem =
    val group = WireProblem.Group("settings")
    problem match
      case Setting.Problem.Unreadable(_) =>
        entry(group, WireProblem.Case("Unreadable"), WireProblem.Text("the settings file cannot be read"))
      case Setting.Problem.Mistyped(_, _) =>
        entry(
          group,
          WireProblem.Case("Mistyped"),
          WireProblem.Text("an environment variable is not of its setting's kind")
        )
      case Setting.Problem.Malformed(_) =>
        entry(group, WireProblem.Case("Malformed"), WireProblem.Text("a setting's value does not parse"))
      case Setting.Problem.Undeclared(_) =>
        entry(
          group,
          WireProblem.Case("Undeclared"),
          WireProblem.Text("the settings file names a key under histmersion that is no setting")
        )

  private def lint(problem: CheckPlan.Problem): WireProblem =
    val (kind, message) = problem match
      case CheckPlan.Problem.Unknown(asked, known) =>
        (
          WireProblem.Case("Unknown"),
          text(
            s"unknown lint rule(s): ${asked.map(_.shown).mkString(", ")} — known rules: ${known.map(_.shown).mkString(", ")}"
          )
        )
      case CheckPlan.Problem.Unserved(rules) =>
        (
          WireProblem.Case("Unserved"),
          text(s"lint rule(s) registered but not yet served by their owner: ${rules.map(_.shown).mkString(", ")}")
        )
      case CheckPlan.Problem.Unregistered(owner, rule) =>
        (
          WireProblem.Case("Unregistered"),
          text(s"the owner ${owner.shown} serves the lint rule ${rule.shown} without registering it")
        )
      case CheckPlan.Problem.Unanswered(rule) =>
        (WireProblem.Case("Unanswered"), text(s"the owner of the lint rule ${rule.shown} did not report it"))
    entry(WireProblem.Group("lint"), kind, message)
