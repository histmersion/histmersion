package com.histmersion.domain.library.acquisition

import com.histmersion.domain.kernel.grant.{Granted, Permission}
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicReference
import scala.caps.SharedCapability
import scala.annotation.tailrec
import scala.util.Try

final case class Retraction(doi: Work.Doi, notice: Assessment.Notice)

object Retraction:
  type Csv = Csv.T
  object Csv extends Newtype[String, Pure]:
    private[Retraction] def text(csv: Csv): String = unwrap(csv)

  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    def of(rows: Vector[Retraction]): Count = carry(rows.size)

  type Field = Field.T
  object Field extends Newtype[String, Pure]:
    private[Retraction] def of(text: String): Field = carry(text)
    extension (field: Field)
      private[Retraction] def written: Work.Written = Work.Written.lift.carried(field)
      private[Retraction] def date: Option[LocalDate] =
        unwrap(field).trim.takeWhile(_ != ' ').split("[/-]").toList match
          case month :: day :: year :: Nil if year.length == 4 && month.forall(_.isDigit) && day.forall(_.isDigit) =>
            Try(LocalDate.of(year.toInt, month.toInt, day.toInt)).toOption
          case year :: month :: day :: Nil if year.length == 4 && month.forall(_.isDigit) && day.forall(_.isDigit) =>
            Try(LocalDate.of(year.toInt, month.toInt, day.toInt)).toOption
          case _ => None

  enum Phase derives CanEqual:
    case Idle, Asked, Running

  final case class Refresh(phase: Phase, failure: Option[Problems])

  final case class Status(rows: Count, source: Scholarly.Address, refresh: Refresh)

  final class Mirror(scholarly: Scholarly, assessments: AssessmentService, source: Scholarly.Address)
      extends SharedCapability:
    private val state = AtomicReference(Refresh(Phase.Idle, None))

    def status()(using Granted[Permission.LibraryRead | Permission.LibraryWrite]): Either[Problems, Status] =
      assessments.mirrored().map(rows => Status(rows, source, state.get()))

    def update()(using Granted.LibraryWrite): Either[Problems, Status] =
      val _ = state.updateAndGet(current =>
        current.phase match
          case Phase.Idle                  => Refresh(Phase.Asked, None)
          case Phase.Asked | Phase.Running => current
      )
      status()

    def drain()(using Granted.LibraryWrite): Either[Problems, Unit] =
      val current = state.get()
      if current.phase != Phase.Asked || !state.compareAndSet(current, Refresh(Phase.Running, None)) then Right(())
      else
        val result = scholarly.retractions().flatMap(csv => assessments.mirror(parsed(csv)))
        state.set(Refresh(Phase.Idle, result.left.toOption))
        result.map(_ => ())

  def parsed(csv: Csv): Vector[Retraction] =
    rows(Csv.text(csv)) match
      case header +: body =>
        val columns = header.map(_.trim.stripPrefix("﻿")).zipWithIndex.toMap
        def column(row: Vector[String], name: String): Option[Field] =
          columns.get(name).flatMap(row.lift).map(_.trim).filter(_.nonEmpty).map(Field.of)
        val read = body.flatMap(row =>
          column(row, "OriginalPaperDOI").flatMap(field => Work.Doi.parsed(field.written)).map { doi =>
            Retraction(
              doi,
              Assessment.Notice(
                nature = column(row, "RetractionNature").map(Assessment.Nature.lift.carried(_)),
                reason = column(row, "Reason").map(Assessment.Reason.lift.carried(_)),
                date = column(row, "RetractionDate").flatMap(_.date).map(Assessment.Day.of)
              )
            )
          }
        )
        read.map(found => found.doi -> found).toMap.values.toVector.sortBy(_.doi)
      case _ => Vector.empty

  private def rows(text: String): Vector[Vector[String]] =
    val rows = Vector.newBuilder[Vector[String]]
    val fields = Vector.newBuilder[String]
    val field = StringBuilder()
    @tailrec def scan(at: Int, quoted: Boolean, touched: Boolean): Unit =
      if at >= text.length then
        if touched || field.nonEmpty then
          fields += field.result()
          rows += fields.result()
      else
        val character = text.charAt(at)
        if quoted then
          if character == '"' && at + 1 < text.length && text.charAt(at + 1) == '"' then
            field += '"'
            scan(at + 2, quoted = true, touched = true)
          else if character == '"' then scan(at + 1, quoted = false, touched = true)
          else
            field += character
            scan(at + 1, quoted = true, touched = true)
        else
          character match
            case '"' => scan(at + 1, quoted = true, touched = true)
            case ',' =>
              fields += field.result()
              field.clear()
              scan(at + 1, quoted = false, touched = true)
            case '\r' => scan(at + 1, quoted = false, touched = touched)
            case '\n' =>
              fields += field.result()
              field.clear()
              rows += fields.result()
              fields.clear()
              scan(at + 1, quoted = false, touched = false)
            case other =>
              field += other
              scan(at + 1, quoted = false, touched = true)
    scan(0, quoted = false, touched = false)
    rows.result().filter(_.exists(_.trim.nonEmpty))
