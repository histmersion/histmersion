package com.histmersion
package domain.automation.models

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

final case class ModelRef(provider: ModelRef.Provider, model: ModelRef.Model) derives CanEqual

object ModelRef:
  type Provider = Provider.T
  object Provider extends Newtype[String, Pure]

  type Model = Model.T
  object Model extends Newtype[String, Pure]
