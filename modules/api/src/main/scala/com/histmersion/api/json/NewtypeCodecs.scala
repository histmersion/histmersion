package com.histmersion
package api.json
import com.histmersion.api.given
import com.github.plokhotnyuk.jsoniter_scala.core.{JsonKeyCodec, JsonReader, JsonValueCodec, JsonWriter}
import io.github.iltotore.iron.RefinedType
import io.github.iltotore.iron.constraint.any.Pure
import sttp.tapir.{Codec, CodecFormat, Schema}
import hearth.kindlings.tapirschemaderivation.KindlingsSchema

import hearth.kindlings.jsoniterjson.Json
import util.json.{JsonCodec, RawJson}
import util.problem.Problem
import util.json.RawJson.asJson
import api.problem.Answer
import api.problem.Answer.{asProblem, entry}
import com.histmersion.lint.{atBoundary, BoundaryKind}
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.Derives, "pending G18 (derives instead of hand-written givens)")
@atBoundary(BoundaryKind.Json, "gives every newtype its JSON codec from its base type")
object NewtypeCodecs:
  export JsonCodec.given

  inline given codec: [T] => (m: RefinedType.Mirror[T]) => (base: JsonValueCodec[m.BaseType]) => JsonValueCodec[T] =
    compiletime.summonFrom {
      case _: (m.ConstraintType =:= Pure) => base.asInstanceOf[JsonValueCodec[T]]
      case _                              =>
        JsonCodec
          .mapped[m.BaseType, m.BaseType](identity, b => m.ops.either(b).map(_ => b))(using base)
          .asInstanceOf[JsonValueCodec[T]]
    }

  def twoStates[E <: reflect.Enum](values: Array[E]): JsonValueCodec[E] = new JsonValueCodec[E]:
    def nullValue: E = null.asInstanceOf[E]
    def decodeValue(in: JsonReader, default: E): E = if in.readBoolean() then values(0) else values(1)
    def encodeValue(x: E, out: JsonWriter): Unit = out.writeVal(x.ordinal == 0)

  def twoStatesSchema[E]: Schema[E] = Schema.schemaForBoolean.as[E]

  given twoCases: [E <: reflect.Enum] => (cases: TwoCases[E]) => JsonValueCodec[E] = twoStates(cases.values)

  given twoCasesSchema: [E <: reflect.Enum] => TwoCases[E] => Schema[E] = twoStatesSchema

  given key: [T] => (m: RefinedType.Mirror[T]) => (base: JsonKeyCodec[m.BaseType]) => JsonKeyCodec[T] =
    base.asInstanceOf[JsonKeyCodec[T]]

  given schema: [T] => (m: RefinedType.Mirror[T]) => (base: Schema[m.BaseType]) => Schema[T] =
    base.as[T]

  given plain: [T] => (m: RefinedType.Mirror[T] { type ConstraintType = Pure })
    => (base: Codec[String, m.BaseType, CodecFormat.TextPlain]) => Codec[String, T, CodecFormat.TextPlain] =
    base.asInstanceOf[Codec[String, T, CodecFormat.TextPlain]]

  given problemCodec: JsonValueCodec[Problem] =
    JsonCodec.mapped[Problem, Json](_.entry.asJson, _.asProblem)

  given problemSchema: Schema[Problem] =
    summon[KindlingsSchema[Answer.Entry]].schema.name(Schema.SName("Problem")).as[Problem]

  given jsonSchema: Schema[Json] = Schema.any
