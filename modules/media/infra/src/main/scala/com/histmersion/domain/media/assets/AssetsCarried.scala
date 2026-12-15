package com.histmersion
package domain.media.assets

import domain.kernel.problem.Problems
import domain.media.MediaExchange
import domain.media.links.MediaReferences
import domain.media.stored.exchange.AssetLine
import kernel.Newtype
import util.data.exchange.{Bundle, Kind}
import util.nonempty.NonEmptyVector

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import io.github.iltotore.iron.constraint.any.Pure

final class AssetsCarried(references: MediaReferences.Exchange):
  def row(value: MediaExchange.Figure): Either[Problems, Bundle.Row] =
    for
      source <- references
        .source(value.source)
        .flatMap(_.toRight(NonEmptyVector.one(Bundle.Refused.InvalidRecord(Kind.Asset.entry, Bundle.File.Lines(1)))))
      line <- AssetLine.of(value, source)
    yield Bundle.Row(
      Text.cursor(value.mark.uid.toString),
      Text.payload(writeToString(line)),
      Vector(Bundle.Blob(value.sha256, value.bytes))
    )

  private object Text extends Newtype[String, Pure]:
    def cursor(value: String): Bundle.Cursor = Bundle.Cursor.lift.carried(carry(value))
    def payload(value: String): Bundle.Payload = Bundle.Payload.lift.carried(carry(value))
