package com.histmersion.api.settings.instance

import com.histmersion.api.kernel.operation.{
  Catalogue,
  Command,
  Exchange,
  Input,
  Operation,
  Output,
  Permission,
  Rationale,
  Rendered,
  Requires,
  Surface,
  Surfaces
}
import com.histmersion.api.kernel.Markdown
import com.histmersion.util.nonempty.NonEmptyVector

sealed trait InstanceOperations[I, O]

object InstanceOperations extends Catalogue[InstanceOperations], Rendered[InstanceOperations]:
  def markdown[I, O](declared: InstanceOperations[I, O], asked: I, answer: O): Markdown =
    InstanceMarkdown.of(declared, answer)

  case object Version extends InstanceOperations[Unit, Info] with Requires[Permission.InstanceRead]
  case object Health extends InstanceOperations[Unit, Health] with Requires[Permission.InstanceRead]
  case object Session extends InstanceOperations[Unit, Session] with Requires[Permission.InstanceRead]
  case object About extends InstanceOperations[Unit, About] with Requires[Permission.InstanceRead]
  case object Config extends InstanceOperations[Unit, UiConfig] with Requires[Permission.InstanceRead]
  case object Commands extends InstanceOperations[Unit, Command.Listing] with Requires[Permission.InstanceRead]

  def operations: Vector[Catalogue.Declared[InstanceOperations, ?, ?]] =
    val version: Catalogue.Declared[InstanceOperations, ?, ?] = declare(Version)
    val health: Catalogue.Declared[InstanceOperations, ?, ?] = declare(Health)
    val session: Catalogue.Declared[InstanceOperations, ?, ?] = declare(Session)
    val about: Catalogue.Declared[InstanceOperations, ?, ?] = declare(About)
    val config: Catalogue.Declared[InstanceOperations, ?, ?] = declare(Config)
    val commands: Catalogue.Declared[InstanceOperations, ?, ?] = declare(Commands)
    Vector(version, health, session, about, config, commands)

  override def words[I, O](declared: InstanceOperations[I, O]): Vector[Command.Word] = declared match
    case Config                                        => Vector(Command.Word("ui"), Command.Word("config"))
    case Version | Health | Session | About | Commands => Command.Word.of(operation(declared).id)

  override def guidance[I, O](declared: InstanceOperations[I, O]): Option[Operation.Guidance] = declared match
    case Health =>
      Some(
        Operation.Guidance(
          "Liveness check for the Histmersion MCP server: whether the server and its database answer, and the " +
            "schema version."
        )
      )
    case Version | Session | About | Config | Commands => None

  def operation[I, O](declared: InstanceOperations[I, O]): Operation[I, O] = declared match
    case Version =>
      Operation(
        id = Operation.Id("version"),
        summary = Operation.Summary("the server's name and version"),
        surfaces = Surfaces.All,
        exchange = Exchange.get(Input.empty.at("api", "version"), Output.body(Operation.json[Info]))
      )
    case Health =>
      Operation(
        id = Operation.Id("health"),
        summary = Operation.Summary("whether the server and its database answer, and the schema version"),
        surfaces = Surfaces.All,
        exchange = Exchange.get(Input.empty.at("api", "health"), Output.body(Operation.json[Health]))
      )
    case Session =>
      Operation(
        id = Operation.Id("session"),
        summary = Operation.Summary("who the request acts as and which permissions it holds"),
        surfaces = Surfaces.All,
        exchange = Exchange.get(Input.empty.at("api", "session"), Output.body(Operation.json[Session]))
      )
    case About =>
      Operation(
        id = Operation.Id("about"),
        summary = Operation.Summary("the server's build, health, jobs and configuration file, with what went wrong"),
        surfaces = Surfaces.All,
        exchange = Exchange.get(Input.empty.at("api", "about"), Output.body(Operation.json[About]))
      )
    case Config =>
      Operation(
        id = Operation.Id("config"),
        summary = Operation.Summary("what the web page is drawn with: tiles, limits, delays, the time range, the map"),
        surfaces = Surfaces.Only(
          NonEmptyVector.of(Surface.Rest, Surface.Cli),
          Rationale(
            "the page's drawing values are no agent's concern, and master's MCP tool config is the settings, " +
              "which the tools settings, settings_write, config_reload and server_restart are"
          )
        ),
        exchange = Exchange.get(Input.empty.at("api", "config"), Output.body(Operation.json[UiConfig]))
      )
    case Commands =>
      Operation(
        id = Operation.Id("commands"),
        summary = Operation.Summary("the commands the command line offers: their words, inputs and requests"),
        surfaces = Surfaces.Only(
          NonEmptyVector.one(Surface.Rest),
          Rationale("the command line builds its commands from this answer; MCP lists its tools itself")
        ),
        exchange = Exchange.get(Input.empty.at("api", "commands"), Output.body(Operation.json[Command.Listing]))
      )
