package com.histmersion.domain.library.query

import com.histmersion.domain.kernel.problem.{Fault, Problems}
import com.histmersion.kernel.Newtype
import com.histmersion.util.database.{Schema, Statement}
import com.histmersion.util.nonempty.NonEmptyVector
import io.github.iltotore.iron.constraint.any.Pure
import java.time.{Clock, Duration, Instant}

trait QueryService:
  def run(asked: Statement.Asked): Either[Problems, QueryService.Answered]
  def relations: Either[Problems, Vector[Schema.Relation]]

object QueryService:
  final case class Answered(result: Statement.Result, count: Count, elapsed: Millis)

  object Answered:
    private[query] def of(result: Statement.Result, elapsed: Millis): Answered =
      Answered(result = result, count = Count.of(result.rows.size), elapsed = elapsed)

  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    private[query] def of(rows: Int): Count = carry(rows)

  type Millis = Millis.T
  object Millis extends Newtype[Long, Pure]:
    private[query] def between(clock: Clock, started: Instant): Millis =
      carry(Duration.between(started, clock.instant()).toMillis)

  def apply(reader: Statement.Reader, clock: Clock): QueryService = Implementation(reader = reader, clock = clock)

  final private class Implementation(reader: Statement.Reader, clock: Clock) extends QueryService:
    def run(asked: Statement.Asked): Either[Problems, Answered] =
      val started = clock.instant()
      for
        statement <- Statement.single(asked)
        result <- reader.run(statement)
      yield Answered.of(result = result, elapsed = Millis.between(clock, started))

    def relations: Either[Problems, Vector[Schema.Relation]] = reader.relations()

  final class InMemory(tables: Vector[Schema.Relation], answers: Map[Statement, Statement.Result], clock: Clock)
      extends QueryService:
    def run(asked: Statement.Asked): Either[Problems, Answered] =
      val started = clock.instant()
      for
        statement <- Statement.single(asked)
        result <- answers
          .get(statement)
          .toRight(
            NonEmptyVector.one(
              Statement.Problem.Failed(Fault(Fault.Failure("InMemory"), Some(Fault.Detail("no answer recorded"))))
            )
          )
      yield Answered.of(result = result, elapsed = Millis.between(clock, started))

    def relations: Either[Problems, Vector[Schema.Relation]] = Right(tables)
