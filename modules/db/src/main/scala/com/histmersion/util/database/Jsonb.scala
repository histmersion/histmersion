package com.histmersion
package util.database
import com.histmersion.util.problem.External
import com.github.plokhotnyuk.jsoniter_scala.core.JsonValueCodec
import com.histmersion.util.json.RawJson.*
import com.histmersion.util.json.RawJson

import com.histmersion.util.problem.Problem

import com.augustnagro.magnum.*
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{atBoundary, BoundaryKind}
import com.histmersion.lint.{tolerated, LintRule}
import com.histmersion.TwoCases

@atBoundary(BoundaryKind.Sql, "reads and writes jsonb columns through the DTO's JSON codec")
object Jsonb:
  enum DropNulls derives CanEqual:
    case DropNulls, KeepNulls
  object DropNulls extends TwoCases[DropNulls]:
    extension (dropNulls: DropNulls) def dropNulls: Boolean = dropNulls == DropNulls
  type JsonText = JsonText.T
  object JsonText extends Newtype[String, Pure]

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def codec[A: JsonValueCodec](fallback: A, dropNulls: DropNulls = DropNulls.KeepNulls): DbCodec[A] = new DbCodec[A]:
    val cols: IArray[Int] = IArray(java.sql.Types.VARCHAR)
    def queryRepr: String = "?"
    def readSingle(rs: java.sql.ResultSet, pos: Int): A = readSingleOption(rs, pos).getOrElse(fallback)
    @tolerated(LintRule.G47Self, "pending G47 (no FQN noise)")
    def readSingleOption(rs: java.sql.ResultSet, pos: Int): Option[A] =
      Option(rs.getString(pos)).map(t => Jsonb.read[A](JsonText(t)).getOrElse(fallback))
    @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
    @tolerated(LintRule.G47Self, "pending G47 (no FQN noise)")
    def writeSingle(a: A, ps: java.sql.PreparedStatement, pos: Int): Unit =
      ps.setString(pos, Jsonb.write(a, dropNulls).value)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
  def optional[A: JsonValueCodec](dropNulls: DropNulls = DropNulls.KeepNulls): DbCodec[Option[A]] =
    DbCodec[Option[String]].biMap(_.flatMap(t => read[A](JsonText(t))), _.map(a => write(a, dropNulls).value))

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def read[A: JsonValueCodec](text: JsonText): Option[A] = decode[A](text).toOption

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
  def decode[A: JsonValueCodec](text: JsonText): Either[Problem, A] =
    RawJson
      .decode[A](text.value)
      .left
      .map(e =>
        Problem.Io.Corrupt(
          Problem.Io.Format.Json,
          Problem.Where("a stored JSON column"),
          Problem.Io.Damage.Unreadable(External.Reported.of(e))
        )
      )

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def write[A: JsonValueCodec](a: A, dropNulls: DropNulls = DropNulls.KeepNulls): JsonText =
    val j = a.asJson
    JsonText((if dropNulls.dropNulls then j.dropNullValues else j).noSpaces)
