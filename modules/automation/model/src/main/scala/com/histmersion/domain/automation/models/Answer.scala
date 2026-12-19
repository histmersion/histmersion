package com.histmersion
package domain.automation.models

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

trait Answer[A]:
  def shape: Answer.Shape
  def decode(text: Message.Text): Either[Answer.Decoding, A]

object Answer:
  final case class Shape(schema: Schema, description: Option[Description]) derives CanEqual

  type Schema = Schema.T
  object Schema extends Newtype[String, Pure]:
    private[models] def written(schema: Schema): String = unwrap(schema)

  type Description = Description.T
  object Description extends Newtype[String, Pure]

  type Path = Path.T
  object Path extends Newtype[String, Pure]:
    private[models] def of(raw: String): Path = carry(raw)

  type Reason = Reason.T
  object Reason extends Newtype[String, Pure]:
    private[models] def of(raw: String): Reason = carry(raw)

  enum Decoding derives CanEqual:
    case NotJson(reason: Reason)
    case Mismatch(path: Path, reason: Reason)
    case NotSchema
