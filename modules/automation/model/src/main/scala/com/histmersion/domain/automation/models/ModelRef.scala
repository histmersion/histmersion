package com.histmersion
package domain.automation.models

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

final case class ModelRef(provider: ModelRef.Provider, model: ModelRef.Model) derives CanEqual:
  def wire: ModelRef.Wire = ModelRef.Wire.of(this)

object ModelRef:
  type Provider = Provider.T
  object Provider extends Newtype[String, Pure]

  type Model = Model.T
  object Model extends Newtype[String, Pure]

  type Wire = Wire.T
  object Wire extends Newtype[String, Pure]:
    def provider(wire: Wire): Provider = Provider.lift.carried(carry(unwrap(wire).takeWhile(_ != ':')))
    private[models] def of(ref: ModelRef): Wire = carry(s"${text(ref.provider)}:${text(ref.model)}")

    private[models] def text[F, D](value: F)(using source: Newtype.Lift[F, String, D]): String =
      unwrap(lift.carried(value))

    private[models] def written(wire: Wire): String = unwrap(wire)

    def parsed(wire: Wire): Either[Misread, ModelRef] =
      val written = unwrap(wire).trim
      val colon = written.indexOf(':')
      if colon > 0 && colon < written.length - 1 then
        Right(
          ModelRef(
            Provider.lift.carried(carry(written.substring(0, colon).trim)),
            Model.lift.carried(carry(written.substring(colon + 1).trim))
          )
        )
      else
        Left(
          Misread.Unreadable(
            Misread.What.Model,
            Misread.Text.of(written),
            Misread.Text.all("anthropic:claude-sonnet-4-5", "claude-code:sonnet")
          )
        )

  given Ordering[ModelRef] = Ordering.by(ref => Wire.written(ref.wire))
