package com.histmersion.api.settings

import com.histmersion.api.kernel.Markdown
import com.histmersion.api.kernel.operation.{
  Catalogue,
  Command,
  Exchange,
  Input,
  Operation,
  Output,
  Permission,
  Rendered,
  Requires,
  Surfaces
}
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import sttp.tapir.query

sealed trait SettingsOperations[I, O]

object SettingsOperations extends Catalogue[SettingsOperations], Rendered[SettingsOperations]:
  def markdown[I, O](declared: SettingsOperations[I, O], asked: I, answer: O): Markdown =
    SettingsMarkdown.of(declared, answer)

  case object Read extends SettingsOperations[Option[Field.Key], Page] with Requires[Permission.SettingsRead]
  case object Save extends SettingsOperations[Write, Written] with Requires[Permission.SettingsWrite]
  case object Reload extends SettingsOperations[Unit, Written.ReloadReport] with Requires[Permission.SettingsWrite]
  case object RestartServer extends SettingsOperations[Unit, Restart] with Requires[Permission.SettingsWrite]

  override def words[I, O](declared: SettingsOperations[I, O]): Vector[Command.Word] = declared match
    case Read          => Vector(Command.Word("config"), Command.Word("get"))
    case Save          => Vector(Command.Word("config"), Command.Word("set"))
    case Reload        => Vector(Command.Word("config"), Command.Word("reload"))
    case RestartServer => Vector(Command.Word("config"), Command.Word("restart"))

  def operations: Vector[Catalogue.Declared[SettingsOperations, ?, ?]] =
    val read: Catalogue.Declared[SettingsOperations, ?, ?] = declare(Read)
    val save: Catalogue.Declared[SettingsOperations, ?, ?] = declare(Save)
    val reload: Catalogue.Declared[SettingsOperations, ?, ?] = declare(Reload)
    val restart: Catalogue.Declared[SettingsOperations, ?, ?] = declare(RestartServer)
    Vector(read, save, reload, restart)

  def operation[I, O](declared: SettingsOperations[I, O]): Operation[I, O] = declared match
    case Read =>
      Operation(
        id = Operation.Id("settings"),
        summary = Operation.Summary("every setting with its default, its value in the file and its effective value"),
        surfaces = Surfaces.All,
        exchange = Exchange.get(
          Input.query(query[Option[Field.Key]]("prefix")).at("api", "settings"),
          Output.body(Operation.json[Page])
        )
      )
    case Save =>
      Operation(
        id = Operation.Id("settings_write"),
        summary = Operation.Summary("change settings in the settings file, keeping everything else written in it"),
        surfaces = Surfaces.All,
        exchange =
          Exchange.post(Input.body(Operation.json[Write]).at("api", "settings"), Output.body(Operation.json[Written]))
      )
    case Reload =>
      Operation(
        id = Operation.Id("config_reload"),
        summary = Operation.Summary(
          "read the settings file again and switch the running server to it in place; settings only a restart " +
            "applies are listed and keep their running values"
        ),
        surfaces = Surfaces.All,
        exchange =
          Exchange.post(Input.empty.at("api", "config", "reload"), Output.body(Operation.json[Written.ReloadReport]))
      )
    case RestartServer =>
      Operation(
        id = Operation.Id("server_restart"),
        summary = Operation.Summary(
          "restart a server that runs under its service, for the settings only a restart applies"
        ),
        surfaces = Surfaces.All,
        exchange = Exchange.post(Input.empty.at("api", "server", "restart"), Output.body(Operation.json[Restart]))
      )
