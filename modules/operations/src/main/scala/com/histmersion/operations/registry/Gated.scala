package com.histmersion
package operations.registry

import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import scala.caps.SharedCapability

trait Gated[I, O] extends SharedCapability:
  def answer(
      input: I,
      authorization: Option[Gated.Authorization],
      human: => Either[Problems, Principal]
  ): Either[Problems, O]

object Gated:
  type Authorization = Authorization.T
  object Authorization extends Newtype[String, Pure]:
    private[registry] def of(text: String): Authorization = carry(text)
