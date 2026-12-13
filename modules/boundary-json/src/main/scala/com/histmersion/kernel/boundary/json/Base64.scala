package com.histmersion
package kernel.boundary.json

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import java.util.Base64 as JavaBase64

import scala.collection.immutable.ArraySeq

type Base64 = Base64.T

object Base64 extends Newtype[String, Pure]:
  def decoded(value: Base64): Either[Failure, ArraySeq[Byte]] =
    try Right(ArraySeq.from(JavaBase64.getDecoder.decode(unwrap(value).trim).iterator))
    catch case error: IllegalArgumentException => Left(Failure.of(Option(error.getMessage).getOrElse("invalid base64")))

  type Failure = Failure.T
  object Failure extends Newtype[String, Pure]:
    private[Base64] def of(reason: String): Failure = carry(reason)
