package com.histmersion
package domain.automation.models

import domain.kernel.problem.Problems

import java.util.concurrent.atomic.AtomicReference

final class FirstCallClient(client: ModelClient) extends ModelClient:
  private val first = AtomicReference(Option.empty[Option[Usage.Tokens]])

  def ref: ModelRef = client.ref
  def features: Set[ModelClient.Feature] = client.features

  def tokens: Option[Usage.Tokens] = first.get().flatten

  def turn(request: ModelTurn.Request): Either[Problems, ModelTurn] =
    val answer = client.turn(request)
    val input = answer.toOption.flatMap(_.usage).map(_.input).filter(tokens => tokens.count > 0L)
    val _ = first.compareAndSet(None, Some(input))
    answer
