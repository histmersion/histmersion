package com.histmersion
package api.data.maintenance

import api.jobs.{JobInfo, JobsOperations}
import api.kernel.Markdown
import api.kernel.operation.{
  Catalogue,
  Command,
  Exchange,
  Input,
  Operation,
  Output,
  Permission,
  Projection,
  Rationale,
  Rendered,
  Requires,
  Surface,
  Surfaces
}
import kernel.boundary.json.NewtypeJson.given
import util.nonempty.NonEmptyVector

import sttp.tapir.query

sealed trait MaintenanceOperations[I, O]

object MaintenanceOperations extends Catalogue[MaintenanceOperations], Rendered[MaintenanceOperations]:
  case object Restore
      extends MaintenanceOperations[Maintenance.Restore, Maintenance.Restored]
      with Requires[Permission.SettingsWrite]
  case object Vacuum extends MaintenanceOperations[Maintenance.Vacuum, JobInfo] with Requires[Permission.SettingsWrite]
  case object Reindex
      extends MaintenanceOperations[(Option[Maintenance.After], Option[Maintenance.Limit]), Maintenance.Reindexed]
      with Requires[Permission.SettingsWrite]
  case object Status extends MaintenanceOperations[Unit, Maintenance.Status] with Requires[Permission.SettingsRead]

  def operations: Vector[Catalogue.Declared[MaintenanceOperations, ?, ?]] =
    val restore: Catalogue.Declared[MaintenanceOperations, ?, ?] = declare(Restore)
    val vacuum: Catalogue.Declared[MaintenanceOperations, ?, ?] = declare(Vacuum)
    val reindex: Catalogue.Declared[MaintenanceOperations, ?, ?] = declare(Reindex)
    val status: Catalogue.Declared[MaintenanceOperations, ?, ?] = declare(Status)
    Vector(restore, vacuum, reindex, status)

  override def words[I, O](declared: MaintenanceOperations[I, O]): Vector[Command.Word] = declared match
    case Restore => Vector(Command.Word("restore"))
    case Vacuum  => Vector(Command.Word("maintenance"), Command.Word("vacuum"))
    case Reindex => Vector(Command.Word("reindex"))
    case Status  => Vector(Command.Word("maintenance"), Command.Word("status"))

  override def projection[I, O](declared: MaintenanceOperations[I, O]): Option[Projection] = declared match
    case Restore =>
      Some(
        Projection(
          argument = Some(Command.Parameter.Name("file")),
          switches = Vector(Command.Parameter.Name("force")),
          confirmation = Some(Projection.Prompt("Replace the server database with this archive?")),
          job = None
        )
      )
    case Vacuum =>
      Some(
        Projection(
          switches = Vector(Command.Parameter.Name("analyze")),
          fields = Vector(
            Projection.Field(
              Command.Parameter.Name("table"),
              Vector(Command.Parameter.Name("tables")),
              Projection.Encoding.Repeated
            )
          ),
          confirmation = None,
          job = Some(
            Projection.Job(
              command = JobsOperations.words(JobsOperations.Show),
              id = Vector(Command.Parameter.Name("id")),
              state = Vector(Command.Parameter.Name("status")),
              pending = Vector(Command.Segment.Text("queued"), Command.Segment.Text("running")),
              done = Command.Segment.Text("done"),
              problems = Vector(Command.Parameter.Name("problems")),
              noWait = Command.Parameter.Name("no-wait")
            )
          )
        )
      )
    case Reindex | Status => None

  def markdown[I, O](declared: MaintenanceOperations[I, O], asked: I, answer: O): Markdown = declared match
    case Restore => Maintenance.restored(answer)
    case Vacuum  => Maintenance.job(answer)
    case Reindex => Maintenance.reindexed(answer)
    case Status  => Maintenance.status(answer)

  def operation[I, O](declared: MaintenanceOperations[I, O]): Operation[I, O] = declared match
    case Restore =>
      Operation(
        Operation.Id("restore"),
        Operation.Summary("restore a confined database backup after draining workers"),
        Surfaces.Only(
          NonEmptyVector.of(Surface.Rest, Surface.Cli),
          Rationale("Restoring a database requires explicit operator confirmation")
        ),
        Exchange.post(
          Input.body(Operation.json[Maintenance.Restore]).at("api", "restore"),
          Output.body(Operation.json[Maintenance.Restored])
        )
      )
    case Vacuum =>
      Operation(
        Operation.Id("vacuum"),
        Operation.Summary("vacuum registered database tables in a background job"),
        Surfaces.All,
        Exchange.post(
          Input.body(Operation.json[Maintenance.Vacuum]).at("api", "maintenance", "vacuum"),
          Output.body(Operation.json[JobInfo])
        )
      )
    case Reindex =>
      Operation(
        Operation.Id("reindex"),
        Operation.Summary("rebuild a bounded, resumable slice of source search chunks"),
        Surfaces.Only(
          NonEmptyVector.of(Surface.Rest, Surface.Cli),
          Rationale("Corpus reindexing is an operator maintenance workflow")
        ),
        Exchange.post(
          Input
            .pair(
              Input.query(query[Option[Maintenance.After]]("after")),
              Input.query(query[Option[Maintenance.Limit]]("limit"))
            )
            .at("api", "reindex"),
          Output.body(Operation.json[Maintenance.Reindexed])
        )
      )
    case Status =>
      Operation(
        Operation.Id("maintenance_status"),
        Operation.Summary("inspect the current exclusive maintenance operation"),
        Surfaces.All,
        Exchange.get(Input.empty.at("api", "maintenance", "status"), Output.body(Operation.json[Maintenance.Status]))
      )
