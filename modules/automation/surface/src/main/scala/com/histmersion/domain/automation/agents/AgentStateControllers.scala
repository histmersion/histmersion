package com.histmersion
package domain.automation.agents

import api.automation.agents.AgentState as WireAgentState
import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import kernel.Newtype
import util.nonempty.NonEmptyVector

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, JsonReaderException}
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import io.github.iltotore.iron.constraint.any.Pure

import java.nio.charset.StandardCharsets.UTF_8
import java.util.Arrays

final class AgentStateControllers(states: AgentStateService):
  def list: Either[Problems, Vector[WireAgentState]] = states.listed.map(_.map(AgentStateControllers.wire))

  def get(key: WireAgentState.Key): Either[Problems, WireAgentState] =
    states.found(AgentStateControllers.key(key)).map(AgentStateControllers.wire)

  def put(key: WireAgentState.Key, asked: WireAgentState.Put): Either[Problems, WireAgentState] =
    AgentStateControllers
      .document(asked.value)
      .flatMap(value => states.put(AgentStateControllers.key(key), value))
      .map(AgentStateControllers.wire)

  def delete(key: WireAgentState.Key): Either[Problems, WireAgentState.Deleted] =
    states
      .delete(AgentStateControllers.key(key))
      .map(gone => WireAgentState.Deleted(WireAgentState.Key.lift.carried(gone), WireAgentState.Done(literal = true)))

object AgentStateControllers:
  enum Problem extends KernelProblem derives CanEqual:
    case NotJson(value: WireAgentState.Value)

    def outcome: Outcome = Outcome.Usage

  private type Text = Text.T
  private object Text extends Newtype[String, Pure]:
    private[AgentStateControllers] def of(value: String): Text = carry(value)
    private[AgentStateControllers] def written(value: Text): String = unwrap(value)

  def key(asked: WireAgentState.Key): Scratch.Key = Scratch.Key.lift.carried(asked)

  def wire(state: Scratch): WireAgentState =
    WireAgentState(
      key = WireAgentState.Key.lift.carried(state.key),
      value = WireAgentState.Value.lift.carried(state.value),
      updatedAt = WireAgentState.At.lift.carried(state.updated)
    )

  def document(asked: WireAgentState.Value): Either[Problems, Scratch.Value] =
    val text = Text.written(Text.lift.carried(asked))
    val parsed =
      try Right(readFromString[Json](text))
      catch case _: JsonReaderException => Left(NonEmptyVector.one(Problem.NotJson(asked)))
    parsed.flatMap(json =>
      Either.cond(
        storable(json),
        Scratch.Value.lift.carried(Text.of(normalised(json))),
        NonEmptyVector.one(Problem.NotJson(asked))
      )
    )

  private def storable(json: Json): Boolean = json match
    case Json.Str(value)          => !value.contains('\u0000')
    case Json.Num(value)          => value.toBigDecimal.isDefined
    case Json.Arr(values)         => values.forall(storable)
    case Json.Obj(fields)         => fields.fields.forall((name, value) => !name.contains('\u0000') && storable(value))
    case Json.Null | Json.Bool(_) => true

  private def normalised(json: Json): String = json match
    case Json.Null        => "null"
    case Json.Bool(value) => if value then "true" else "false"
    case Json.Num(value)  => value.toBigDecimal.fold(value.value)(_.bigDecimal.toPlainString)
    case Json.Str(value)  => quoted(value)
    case Json.Arr(values) => values.map(normalised).mkString("[", ", ", "]")
    case Json.Obj(fields) =>
      val last = fields.fields.reverse.distinctBy(_._1)
      last
        .sortWith((a, b) => byteOrder(a = a._1, b = b._1) < 0)
        .map((name, value) => s"${quoted(name)}: ${normalised(value)}")
        .mkString("{", ", ", "}")

  private def byteOrder(a: String, b: String): Int =
    val left = a.getBytes(UTF_8)
    val right = b.getBytes(UTF_8)
    if left.length != right.length then Integer.compare(left.length, right.length)
    else Arrays.compareUnsigned(left, right)

  private def quoted(text: String): String =
    text
      .map {
        case '"'                      => "\\\""
        case '\\'                     => "\\\\"
        case '\b'                     => "\\b"
        case '\f'                     => "\\f"
        case '\n'                     => "\\n"
        case '\r'                     => "\\r"
        case '\t'                     => "\\t"
        case control if control < ' ' => f"\\u${control.toInt}%04x"
        case other                    => other.toString
      }
      .mkString("\"", "", "\"")
