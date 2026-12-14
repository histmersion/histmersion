package com.histmersion
package util.data.stored

import domain.kernel.problem.Problems
import kernel.boundary.json.NewtypeJson.given
import util.data.exchange.{Bundle, Entry, Kind}
import util.nonempty.NonEmptyVector

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, JsonReaderException}
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec

private[data] object StoredBundleReferences:
  final case class Source(
      uid: Bundle.Uid,
      bodySha256: Option[Bundle.Digest],
      originalSha256: Option[Bundle.Digest]
  ) derives KindlingsJsonValueCodec

  def read(entry: Entry, payload: Bundle.Payload, line: Bundle.File.Lines): Either[Problems, Bundle.References] =
    if !entry.record.contains(Kind.Source) then Left(NonEmptyVector.one(Bundle.Refused.InvalidRecord(entry.name, line)))
    else
      try
        val source = readFromString[Source](Bundle.Payload.text(payload))
        Right(
          Bundle.References(Some(source.uid), Vector.empty, source.bodySha256.toVector ++ source.originalSha256)
        )
      catch case _: JsonReaderException => Left(NonEmptyVector.one(Bundle.Refused.InvalidRecord(entry.name, line)))
