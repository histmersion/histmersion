package com.histmersion.domain.library.stored

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonReaderException}
import com.histmersion.domain.library.acquisition.{Assessment, Work}
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import java.time.LocalDate

final case class StoredNotices(
    retractionWatch: Vector[StoredNotices.Notice],
    crossrefUpdates: Vector[StoredNotices.Update]
) derives KindlingsJsonValueCodec

object StoredNotices:
  final case class Notice(nature: Option[Assessment.Nature], reason: Option[Assessment.Reason], date: Option[LocalDate])
      derives KindlingsJsonValueCodec

  final case class Update(
      kind: Option[Assessment.Update.Kind],
      label: Option[Assessment.Update.Label],
      doi: Option[Work.Doi]
  ) derives KindlingsJsonValueCodec

  def written(notices: Vector[Assessment.Notice], updates: Vector[Assessment.Update]): String =
    writeToString(
      StoredNotices(
        notices.map(notice => Notice(notice.nature, notice.reason, notice.date)),
        updates.map(update => Update(update.kind, update.label, update.doi))
      )
    )

  def read(document: String): Option[(Vector[Assessment.Notice], Vector[Assessment.Update])] =
    try
      val stored = readFromString[StoredNotices](document)
      Some(
        (
          stored.retractionWatch.map(notice => Assessment.Notice(notice.nature, notice.reason, notice.date)),
          stored.crossrefUpdates.map(update => Assessment.Update(update.kind, update.label, update.doi))
        )
      )
    catch case _: JsonReaderException => None
