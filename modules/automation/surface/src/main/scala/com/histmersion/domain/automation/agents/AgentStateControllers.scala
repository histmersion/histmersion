package com.histmersion
package domain.automation.agents

import api.automation.agents.AgentState as WireAgentState
import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import kernel.Newtype
import util.nonempty.NonEmptyVector
import util.runtime.Live

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, JsonReaderException}
import hearth.kindlings.jsoniterjson.{Json, JsonNumber}
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import io.github.iltotore.iron.constraint.any.Pure

import java.math.BigDecimal as Decimal
import java.nio.charset.StandardCharsets.UTF_8
import java.util.Arrays

final class AgentStateControllers(states: AgentStateService, limits: Live[Scratch.Limits]):
  def list: Either[Problems, Vector[WireAgentState]] = states.listed.map(_.map(AgentStateControllers.wire))

  def get(key: WireAgentState.Key): Either[Problems, WireAgentState] =
    states.found(AgentStateControllers.key(key)).map(AgentStateControllers.wire)

  def put(key: WireAgentState.Key, asked: WireAgentState.Put): Either[Problems, WireAgentState] =
    AgentStateControllers
      .document(asked.value, limits.current)
      .flatMap(value => states.put(AgentStateControllers.key(key), value))
      .map(AgentStateControllers.wire)

  def delete(key: WireAgentState.Key): Either[Problems, WireAgentState.Deleted] =
    states
      .delete(AgentStateControllers.key(key))
      .map(gone => WireAgentState.Deleted(WireAgentState.Key.lift.carried(gone), WireAgentState.Done(literal = true)))

object AgentStateControllers:
  enum Problem extends KernelProblem derives CanEqual:
    case NotJson(value: WireAgentState.Value)
    case LongNumber(most: Scratch.Digits)
    case TooLarge(most: Scratch.Bytes)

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

  def document(
      asked: WireAgentState.Value,
      limits: Scratch.Limits,
      storage: Option[RunService.DocumentLimits] = None
  ): Either[Problems, Scratch.Value] =
    val text = Text.written(Text.lift.carried(asked))
    for
      _ <- Either.cond(
        limits.bytes.admitsBytes(utf8Length(text)),
        (),
        NonEmptyVector.one(Problem.TooLarge(limits.bytes))
      )
      json <-
        try Right(readFromString[Json](text))
        catch case _: JsonReaderException => Left(NonEmptyVector.one(Problem.NotJson(asked)))
      _ <- Either.cond(storable(json, storage), (), NonEmptyVector.one(Problem.NotJson(asked)))
      _ <- Either.cond(
        numbers(json).forall(number => limits.digits.admitsDigits(digits(number))),
        (),
        NonEmptyVector.one(Problem.LongNumber(limits.digits))
      )
      _ <- Either.cond(limits.bytes.admitsBytes(size(json)), (), NonEmptyVector.one(Problem.TooLarge(limits.bytes)))
    yield Scratch.Value.lift.carried(Text.of(normalised(json)))

  private def exact(value: JsonNumber): Option[Decimal] = value.toBigDecimal.map(_.bigDecimal)

  private def digits(number: Decimal): Long =
    val precision = number.precision.toLong
    val scale = number.scale.toLong
    if number.signum == 0 && scale <= 0 then 1L
    else if scale <= 0 then precision - scale
    else Math.max(precision, scale + 1L)

  private def plainLength(number: Decimal): Long =
    digits(number) + (if number.signum < 0 then 1L else 0L) + (if number.scale > 0 then 1L else 0L)

  private def numbers(json: Json): Vector[Decimal] = json match
    case Json.Num(value)                        => exact(value).toVector
    case Json.Arr(values)                       => values.toVector.flatMap(numbers)
    case Json.Obj(fields)                       => fields.fields.toVector.flatMap((_, value) => numbers(value))
    case Json.Null | Json.Bool(_) | Json.Str(_) => Vector.empty

  private def storable(json: Json, storage: Option[RunService.DocumentLimits]): Boolean = json match
    case Json.Str(value) => !value.contains('\u0000')
    case Json.Num(value) =>
      exact(value).exists(number => storage.forall(_.fits(number)))
    case Json.Arr(values) => values.forall(storable(_, storage))
    case Json.Obj(fields) => fields.fields.forall((name, value) => !name.contains('\u0000') && storable(value, storage))
    case Json.Null | Json.Bool(_) => true

  private def kept(fields: Vector[(String, Json)]): Vector[(String, Json)] =
    fields.reverse.distinctBy(_._1).sortWith((a, b) => byteOrder(a = a._1, b = b._1) < 0)

  private def joined(parts: Vector[Long]): Long =
    if parts.isEmpty then 2L else parts.sum + 2L + 2L * (parts.size - 1).toLong

  private def size(json: Json): Long = json match
    case Json.Null        => 4L
    case Json.Bool(value) => if value then 4L else 5L
    case Json.Num(value)  => exact(value).fold(utf8Length(value.value).toLong)(plainLength)
    case Json.Str(value)  => utf8Length(quoted(value)).toLong
    case Json.Arr(values) => joined(values.toVector.map(size))
    case Json.Obj(fields) =>
      joined(kept(fields.fields.toVector).map((name, value) => utf8Length(quoted(name)).toLong + 2L + size(value)))

  private def normalised(json: Json): String = json match
    case Json.Null        => "null"
    case Json.Bool(value) => if value then "true" else "false"
    case Json.Num(value)  => exact(value).fold(value.value)(_.toPlainString)
    case Json.Str(value)  => quoted(value)
    case Json.Arr(values) => values.map(normalised).mkString("[", ", ", "]")
    case Json.Obj(fields) =>
      kept(fields.fields.toVector)
        .map((name, value) => s"${quoted(name)}: ${normalised(value)}")
        .mkString("{", ", ", "}")

  private def utf8Length(text: String): Int = text.getBytes(UTF_8).length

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
