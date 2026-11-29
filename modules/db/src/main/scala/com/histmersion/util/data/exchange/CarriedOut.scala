package com.histmersion
package util.data.exchange

import io.github.iltotore.iron.constraint.any.Pure

final case class CarriedOut(payload: CarriedOut.Payload, asOf: Option[CarriedOut.AsOf], blobs: List[BlobOut] = Nil)

object CarriedOut:
  type Payload = Payload.T
  object Payload extends Newtype[Array[Byte], Pure]

  type AsOf = AsOf.T
  object AsOf extends Newtype[String, Pure]
