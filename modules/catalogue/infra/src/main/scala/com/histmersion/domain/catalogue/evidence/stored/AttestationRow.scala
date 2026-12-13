package com.histmersion
package domain.catalogue.evidence.stored

import domain.catalogue.events.Event
import domain.catalogue.evidence.Attestation
import domain.kernel.problem.Problems
import util.database.{DatabaseProblem, Schema}
import util.nonempty.NonEmptyVector

final case class AttestationRow(
    id: Attestation.Id,
    citekey: Event.Citekey,
    targetType: Attestation.TargetType.Raw,
    targetId: String,
    quote: Option[String],
    prefix: Option[String],
    suffix: Option[String],
    charStart: Option[Int],
    charEnd: Option[Int],
    chunkOrd: Option[Int],
    page: Option[String],
    canvas: Option[String],
    xywh: Option[String],
    ctsUrn: Option[String],
    note: Option[String]
):
  def attestation: Either[Problems, Attestation] =
    for parsed <- Attestation.TargetType
        .parse(targetType)
        .toRight(AttestationRow.unreadable(Schema.Column("target_type")))
    yield Attestation(
      id = id,
      citekey = citekey,
      targetType = parsed,
      targetId = Attestation.TargetId.lifted(targetId),
      quote = quote.map(Attestation.Quote.lifted),
      prefix = prefix.map(Attestation.Prefix.lifted),
      suffix = suffix.map(Attestation.Suffix.lifted),
      charStart = charStart.map(Attestation.CharStart.lifted),
      charEnd = charEnd.map(Attestation.CharEnd.lifted),
      chunkOrd = chunkOrd.map(Attestation.ChunkOrd.lifted),
      page = page.map(Attestation.PageLabel.lifted),
      canvas = canvas.map(Attestation.Canvas.lifted),
      xywh = xywh.map(Attestation.Xywh.lifted),
      ctsUrn = ctsUrn.map(Attestation.CtsUrn.lifted),
      note = note.map(Attestation.Note.lifted)
    )

object AttestationRow:
  type Tuple = (
      (Attestation.Id, Event.Citekey, Attestation.TargetType.Raw, String),
      (Option[String], Option[String], Option[String], Option[Int]),
      (Option[Int], Option[Int], Option[String], Option[String]),
      (Option[String], Option[String], Option[String])
  )

  def fromTuple(tuple: Tuple): AttestationRow =
    AttestationRow(
      id = tuple._1._1,
      citekey = tuple._1._2,
      targetType = tuple._1._3,
      targetId = tuple._1._4,
      quote = tuple._2._1,
      prefix = tuple._2._2,
      suffix = tuple._2._3,
      charStart = tuple._2._4,
      charEnd = tuple._3._1,
      chunkOrd = tuple._3._2,
      page = tuple._3._3,
      canvas = tuple._3._4,
      xywh = tuple._4._1,
      ctsUrn = tuple._4._2,
      note = tuple._4._3
    )

  def unreadable(column: Schema.Column): Problems =
    NonEmptyVector.one(DatabaseProblem.Unreadable(table = Schema.Table("attestations"), column = column))

  def decoded(rows: Vector[AttestationRow]): Either[Problems, Vector[Attestation]] =
    val read = rows.map(_.attestation)
    NonEmptyVector.from(read.flatMap(_.left.toOption.toVector.flatMap(_.toVector))).toLeft(read.flatMap(_.toOption))
