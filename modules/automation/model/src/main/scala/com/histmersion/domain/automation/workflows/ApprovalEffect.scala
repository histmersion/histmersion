package com.histmersion
package domain.automation.workflows

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

trait ApprovalEffect:
  def subject: ApprovalEffect.Subject

object ApprovalEffect:
  type Subject = Subject.T
  object Subject extends Newtype[String, Pure]
