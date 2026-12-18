package com.histmersion
package api.automation.agents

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
  Rendered,
  Requires,
  Surfaces
}
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure
import sttp.tapir.path

sealed trait AgentStateOperations[I, O]

object AgentStateOperations extends Catalogue[AgentStateOperations], Rendered[AgentStateOperations]:
  case object ListStates extends AgentStateOperations[Unit, Vector[AgentState]] with Requires[Permission.ResearchRead]
  case object GetState extends AgentStateOperations[AgentState.Key, AgentState] with Requires[Permission.ResearchRead]
  case object PutState
      extends AgentStateOperations[(AgentState.Key, AgentState.Put), AgentState]
      with Requires[Permission.ResearchWrite]
  case object DeleteState
      extends AgentStateOperations[AgentState.Key, AgentState.Deleted]
      with Requires[Permission.ResearchWrite]

  def operations: Vector[Catalogue.Declared[AgentStateOperations, ?, ?]] =
    val listed: Catalogue.Declared[AgentStateOperations, ?, ?] = declare(ListStates)
    val got: Catalogue.Declared[AgentStateOperations, ?, ?] = declare(GetState)
    val put: Catalogue.Declared[AgentStateOperations, ?, ?] = declare(PutState)
    val deleted: Catalogue.Declared[AgentStateOperations, ?, ?] = declare(DeleteState)
    Vector(listed, got, put, deleted)

  override def words[I, O](declared: AgentStateOperations[I, O]): Vector[Command.Word] = declared match
    case ListStates  => Vector(Command.Word("agent-state"), Command.Word("list"))
    case GetState    => Vector(Command.Word("agent-state"), Command.Word("get"))
    case PutState    => Vector(Command.Word("agent-state"), Command.Word("set"))
    case DeleteState => Vector(Command.Word("agent-state"), Command.Word("delete"))

  private type ProjectionText = ProjectionText.T
  private object ProjectionText extends Newtype[String, Pure]:
    private[AgentStateOperations] def of(text: String): ProjectionText = carry(text)

  private def name(text: String): Command.Parameter.Name = Command.Parameter.Name.lift.carried(ProjectionText.of(text))

  override def projection[I, O](declared: AgentStateOperations[I, O]): Option[Projection] = declared match
    case PutState =>
      Some(
        Projection(
          fields = Vector(Projection.Field(name("value"), Vector(name("value")), Projection.Encoding.Text)),
          confirmation = None,
          job = None
        )
      )
    case ListStates | GetState | DeleteState => None

  def markdown[I, O](declared: AgentStateOperations[I, O], asked: I, answer: O): Markdown = declared match
    case ListStates  => AgentState.listed(answer)
    case GetState    => AgentState.markdown(answer)
    case PutState    => AgentState.markdown(answer)
    case DeleteState => AgentState.Deleted.markdown(answer)

  private def listed: KindlingsJsonValueCodec[Vector[AgentState]] = summon[KindlingsJsonValueCodec[Vector[AgentState]]]
  private def shape: KindlingsSchema[Vector[AgentState]] = summon[KindlingsSchema[Vector[AgentState]]]

  private def key: Input[AgentState.Key] =
    Input.capture(path[AgentState.Key]("key").description("the state's key"))

  def operation[I, O](declared: AgentStateOperations[I, O]): Operation[I, O] = declared match
    case ListStates =>
      Operation(
        id = Operation.Id("agent_state_list"),
        summary = Operation.Summary(
          "the agents' state: a key-value store of JSON documents that survives across sessions, every key in " +
            "byte order"
        ),
        surfaces = Surfaces.All,
        exchange = Exchange.get(
          Input.empty.at("api", "agent-state"),
          Output.body(Operation.json[Vector[AgentState]](using listed, shape))
        )
      )
    case GetState =>
      Operation(
        id = Operation.Id("agent_state"),
        summary = Operation.Summary("one entry of the agents' state: its JSON document and when it was last set"),
        surfaces = Surfaces.All,
        exchange = Exchange.get(key.at("api", "agent-state"), Output.body(Operation.json[AgentState]))
      )
    case PutState =>
      Operation(
        id = Operation.Id("put_agent_state"),
        summary = Operation.Summary(
          "set one entry of the agents' state (an upsert): value is a JSON document as text, stored as the " +
            "database normalises it (keys sorted, one space after each colon and comma)"
        ),
        surfaces = Surfaces.All,
        exchange = Exchange.put(
          Input.pair(key.at("api", "agent-state"), Input.body(Operation.json[AgentState.Put])),
          Output.body(Operation.json[AgentState])
        )
      )
    case DeleteState =>
      Operation(
        id = Operation.Id("delete_agent_state"),
        summary = Operation.Summary("delete one entry of the agents' state"),
        surfaces = Surfaces.All,
        exchange = Exchange.delete(key.at("api", "agent-state"), Output.body(Operation.json[AgentState.Deleted]))
      )
