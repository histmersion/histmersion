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
  ): Secret[RunToken.Text] = scoped(definition, step, reads, lifetime, RunToken.Authority.unrestricted)

  def scoped(
      definition: AgentDefinition.Name,
      step: AgentRun.Step,
      reads: Set[AgentTool.Contribution.Read],
      lifetime: RunToken.Lifetime,
      authority: RunToken.Authority
  ): Secret[RunToken.Text] =
    val now = clock.instant()
    val drawn = Vector.fill(RunTokens.longs)(HexFormat.of().toHexDigits(random.nextLong())).mkString
    val text = Secret(RunToken.Text.drawn(RunTokens.prefix + drawn))
    val token = RunToken(text, definition, step, reads, RunToken.Expiry.of(now, lifetime), authority)
    val _ = state.updateAndGet(tokens => tokens.filter(_.live(now)) :+ token)
    text

  def revoked(step: AgentRun.Step): Unit =
    val _ = state.updateAndGet(_.filterNot(_.step == step))

  def revoked(run: AgentRun.Id): Unit =
    val _ = state.updateAndGet(_.filterNot(_.step.run == run))

  def admitted(offered: RunToken.Offered, path: RunToken.Path): Either[Problems, RunToken.Admission] =
    val now = clock.instant()
    state.get().filter(token => token.proves(offered) && token.live(now)) match
      case Vector(token) =>
        token.authorized.left.map(_ => NonEmptyVector.one(RunToken.Refused.Unauthenticated)).flatMap { reads =>
          path match
            case RunToken.Path.Agent(asked) if asked != token.definition =>
              Left(NonEmptyVector.one(RunToken.Refused.OtherAgent(holder = token.definition, asked = asked)))
            case RunToken.Path.Agent(_) | RunToken.Path.Shared =>
              Right(RunToken.Admission(token.definition, token.step, reads))
        }
      case _ => Left(NonEmptyVector.one(RunToken.Refused.Unauthenticated))

  def during(admission: RunToken.Admission, step: AgentRun.Step): Either[Problems, RunToken.Admission] =
    if admission.step == step then Right(admission)
    else Left(NonEmptyVector.one(RunToken.Refused.OtherStep(holder = admission.step, asked = step)))

  def publishing[A](offered: RunToken.Offered, path: RunToken.Path)(
      work: => Either[Problems, A]
  ): Either[Problems, A] = state.atomically {
    state.get().filter(token => token.proves(offered) && token.live(clock.instant())) match
      case Vector(token) =>
        token.authorized.left.map(_ => NonEmptyVector.one(RunToken.Refused.Unauthenticated)).flatMap { _ =>
          path match
            case RunToken.Path.Agent(asked) if asked != token.definition =>
              Left(NonEmptyVector.one(RunToken.Refused.OtherAgent(holder = token.definition, asked = asked)))
            case RunToken.Path.Agent(_) | RunToken.Path.Shared =>
              token.publishing {
                work.flatMap(answer =>
                  Either.cond(
                    token.live(clock.instant()),
                    answer,
                    NonEmptyVector.one(RunToken.Refused.Unauthenticated)
                  )
                )
              }
        }
      case _ => Left(NonEmptyVector.one(RunToken.Refused.Unauthenticated))
  }

object RunTokens:
  private[agents] def prefix: String = "hmrt_"
  private def longs: Int = 4
