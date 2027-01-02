package com.histmersion
package api.data.backup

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
import kernel.boundary.json.WireConfig.given
import kernel.boundary.text.Show.shown
import util.nonempty.NonEmptyVector

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import sttp.tapir.path

sealed trait BackupOperations[I, O]

object BackupOperations extends Catalogue[BackupOperations], Rendered[BackupOperations]:
  case object Create extends BackupOperations[Unit, Backup.Status] with Requires[Permission.DataBackup]
  case object Status extends BackupOperations[Unit, Backup.Status] with Requires[Permission.SettingsRead]
  case object List extends BackupOperations[Unit, Vector[Backup.Info]] with Requires[Permission.SettingsRead]
  case object Download extends BackupOperations[Backup.File, Backup.Info] with Requires[Permission.SettingsRead]

  def operations: Vector[Catalogue.Declared[BackupOperations, ?, ?]] =
    val create: Catalogue.Declared[BackupOperations, ?, ?] = declare(Create)
    val status: Catalogue.Declared[BackupOperations, ?, ?] = declare(Status)
    val list: Catalogue.Declared[BackupOperations, ?, ?] = declare(List)
    val download: Catalogue.Declared[BackupOperations, ?, ?] = declare(Download)
    Vector(create, status, list, download)

  override def words[I, O](declared: BackupOperations[I, O]): Vector[Command.Word] = declared match
    case Create   => Vector(Command.Word("backup"))
    case Status   => Vector(Command.Word("backup"), Command.Word("status"))
    case List     => Vector(Command.Word("backups"))
    case Download => Vector(Command.Word("backups"), Command.Word("download"))

  override def projection[I, O](declared: BackupOperations[I, O]): Option[Projection] = declared match
    case Create =>
      Some(
        Projection(
          transfer = Some(
            Projection.Transfer(
              Command.Parameter.Name("output"),
              words(Download),
              Vector(Command.Parameter.Name("file")),
              Some(
                Projection.Follow(
                  words(Status),
                  Vector(Command.Parameter.Name("state")),
                  Command.Segment.Text("running"),
                  Command.Segment.Text("done"),
                  Vector(Command.Parameter.Name("problems"))
                )
              ),
              directory = Some(Command.Parameter.Name("download"))
            )
          ),
          confirmation = None,
          job = None
        )
      )
    case Download =>
      Some(
        Projection(
          transfer = Some(
            Projection.Transfer(
              Command.Parameter.Name("output"),
              Vector.empty,
              Vector.empty,
              None
            )
          ),
          confirmation = None,
          job = None
        )
      )
    case Status | List => None

  def markdown[I, O](declared: BackupOperations[I, O], asked: I, answer: O): Markdown = declared match
    case Create   => Backup.progress(answer)
    case Status   => Backup.progress(answer)
    case List     => Backup.listing(answer)
    case Download => Backup.listing(Vector(answer))

  def operation[I, O](declared: BackupOperations[I, O]): Operation[I, O] = declared match
    case Create =>
      Operation(
        Operation.Id("backup"),
        Operation.Summary("create a custom-format database backup"),
        Surfaces.All,
        Exchange.post(Input.empty.at("api", "backup"), Output.body(Operation.json[Backup.Status]))
      )
    case Status =>
      Operation(
        Operation.Id("backup_status"),
        Operation.Summary("inspect the most recent backup"),
        Surfaces.All,
        Exchange.get(Input.empty.at("api", "backup", "status"), Output.body(Operation.json[Backup.Status]))
      )
    case List =>
      Operation(
        Operation.Id("backups"),
        Operation.Summary("list backup archives, newest first"),
        Surfaces.All,
        Exchange.get(
          Input.empty.at("api", "backups"),
          Output.body(
            Operation.json[Vector[Backup.Info]](using
              summon[KindlingsJsonValueCodec[Vector[Backup.Info]]],
              summon[KindlingsSchema[Vector[Backup.Info]]]
            )
          )
        )
      )
    case Download =>
      Operation(
        Operation.Id("backup_download"),
        Operation.Summary("download a backup archive"),
        Surfaces.Only(
          NonEmptyVector.of(Surface.Rest, Surface.Cli),
          Rationale("MCP lists archives; binary files are downloaded over HTTP")
        ),
        Exchange.get(
          Input.capture(path[Backup.File]("file")).at("api", "backups"),
          Output
            .body(Operation.json[Backup.Info])
            .streamed(info =>
              Output.Download(
                contentType = "application/octet-stream",
                disposition = s"attachment; filename=\"${info.file.shown}\"",
                Some(Output.Download.Bytes.lift.carried(info.bytes))
              )
            )
        )
      )
