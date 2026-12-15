package com.histmersion
package domain.media.links

import domain.kernel.problem.Problems
import domain.media.MediaExchange
import domain.media.data.MediaReferences
import domain.media.stored.exchange.AssetLinkLine
import kernel.Newtype
import util.data.exchange.Bundle

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import io.github.iltotore.iron.constraint.any.Pure

final class AssetLinksCarried(references: MediaReferences):
  def row(value: MediaExchange.Link): Either[Problems, Bundle.Row] =
    references.target(value.prepared.input.target).map { target =>
      Bundle.Row(
        Text.cursor(value.prepared.uid.toString),
        Text.payload(writeToString(AssetLinkLine.of(value, target))),
        Vector.empty
      )
    }

  private object Text extends Newtype[String, Pure]:
    def cursor(value: String): Bundle.Cursor = Bundle.Cursor.lift.carried(carry(value))
    def payload(value: String): Bundle.Payload = Bundle.Payload.lift.carried(carry(value))
