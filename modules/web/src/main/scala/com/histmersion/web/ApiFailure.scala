package com.histmersion
package web
import com.histmersion.util.problem.{Legacy, Problem}
import com.histmersion.util.problem.Text.{sentence, sentences}

import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

import scala.scalajs.js

import org.scalajs.dom

import sttp.client4.*
import com.histmersion.api.Api
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

final case class ApiFailure(status: ApiFailure.Status, error: Api.Error)
    extends Exception(error.problems.sentences.mkString("; ")):
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def unauthorized: Boolean = status.value == 401
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def conflict: Boolean = status.value == 412
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def duplicate: Boolean = status.value == 409

object ApiFailure:
  type Status = Status.T
  object Status extends Newtype[Int, Pure]

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(LintRule.G60FromString, "pending G60 (problems built from cases, not text)")
  def of(status: Status, decoded: Option[Api.Error]): ApiFailure =
    ApiFailure(
      status,
      decoded.getOrElse(Api.Error(Problem.Unclassified(Legacy.Text(status.value match
        case 401 => "the server needs its API key for this request"
        case 403 => "the server refused this request"
        case 0   => "the server could not be reached"
        case s   => s"unexpected response from the server (HTTP $s)"))))
    )
