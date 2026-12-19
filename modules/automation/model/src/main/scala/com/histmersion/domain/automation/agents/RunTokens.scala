package com.histmersion
package domain.automation.agents

import domain.automation.subjects.AgentRun
import domain.kernel.problem.Problems
import kernel.Secret
import util.database.SharedState
import util.nonempty.NonEmptyVector

import java.time.Clock
import java.util.HexFormat
import java.util.random.RandomGenerator

final class RunTokens(clock: Clock, random: RandomGenerator, state: SharedState[Vector[RunToken]]):
  def issued(
      definition: AgentDefinition.Name,
      step: AgentRun.Step,
      reads: Set[AgentTool.Contribution.Read],
      lifetime: RunToken.Lifetime
  ): Secret[RunToken.Text] =
    val now = clock.instant()
    val drawn = Vector.fill(RunTokens.longs)(HexFormat.of().toHexDigits(random.nextLong())).mkString
    val text = Secret(RunToken.Text.drawn(RunTokens.prefix + drawn))
    val token = RunToken(text, definition, step, reads, RunToken.Expiry.of(now, lifetime))
    val _ = state.updateAndGet(tokens => tokens.filter(_.live(now)) :+ token)
    text

  def revoked(step: AgentRun.Step): Unit =
    val _ = state.updateAndGet(_.filterNot(_.step == step))

  def admitted(offered: RunToken.Offered, path: RunToken.Path): Either[Problems, RunToken.Admission] =
    val now = clock.instant()
    state.get().filter(token => token.live(now) && token.proves(offered)) match
      case Vector(token) =>
        path match
          case RunToken.Path.Agent(asked) if asked != token.definition =>
            Left(NonEmptyVector.one(RunToken.Refused.OtherAgent(holder = token.definition, asked = asked)))
          case RunToken.Path.Agent(_) | RunToken.Path.Shared =>
            Right(RunToken.Admission(token.definition, token.step, token.reads))
      case _ => Left(NonEmptyVector.one(RunToken.Refused.Unauthenticated))

  def during(admission: RunToken.Admission, step: AgentRun.Step): Either[Problems, RunToken.Admission] =
    if admission.step == step then Right(admission)
    else Left(NonEmptyVector.one(RunToken.Refused.OtherStep(holder = admission.step, asked = step)))

object RunTokens:
  private[agents] def prefix: String = "hmrt_"
  private def longs: Int = 4
