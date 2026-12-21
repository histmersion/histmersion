package com.histmersion
package domain.automation.models

import api.automation.models.{ModelsInfo, QuotaGuardInfo}
import domain.automation.agents.{RunToken, RunTokens}
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import kernel.Newtype
import kernel.boundary.text.Show.shown
import operations.grant.{Authorizer, Grant}
import operations.registry.Gated
import util.database.SharedTransactor
import util.http.Header
import util.runtime.Live

import io.github.iltotore.iron.constraint.any.Pure

import java.time.Clock

final class QuotaGuardControllers(
    tokens: RunTokens,
    pools: PlanPoolService,
    settings: Live[PlanRefresh.Settings],
    shared: SharedTransactor,
    authorizer: Authorizer,
    clock: Clock
) extends Gated[QuotaGuardInfo, QuotaGuardInfo.Reply]:
  def answer(
      input: QuotaGuardInfo,
      authorization: Option[Gated.Authorization],
      human: => Either[Problems, Principal]
  ): Either[Problems, QuotaGuardInfo.Reply] =
    QuotaGuardControllers.admitted(tokens, authorizer, authorization, human)(report(input))

  private def report(input: QuotaGuardInfo): Either[Problems, QuotaGuardInfo.Reply] = shared.atomically {
    val now = Spend.At.now(clock)
    val pool = PlanPool.ClaudePlan
    val source = if input.source == QuotaGuardInfo.Source("interactive") then PlanReading.Source.Interactive
    else PlanReading.Source.Mod
    val readings = input.rateLimits.map { window =>
      PlanReading(
        window = PlanReading.Window(PlanReading.Limit("claude"), PlanReading.Kind.lift.carried(window.kind), None),
        used = PlanReading.Percent.lift.carried(window.percentUsed),
        resetsAt = window.resetsAt.map(Spend.At.lift.carried(_)),
        rejected = PlanReading.Rejected.Accepted,
        observedAt = now,
        source = source
      )
    }
    for
      _ <- pools.record(pool, readings)
      stored <- pools.readings(pool)
      state <- pools.state(pool)
    yield PlanStanding.of(stored, state, settings.current.rules(pool, state), now, None).verdict match
      case PlanStanding.Verdict.Usable(_)           => QuotaGuardInfo.Reply(QuotaGuardInfo.Allow.yes, None, None)
      case PlanStanding.Verdict.Blocked(why, until) =>
        QuotaGuardInfo.Reply(
          QuotaGuardInfo.Allow.no,
          Some(
            QuotaGuardInfo.Reason.lift
              .carried(QuotaGuardControllers.Text.of(why.map(ModelWording.blocked).map(_.shown).mkString("; ")))
          ),
          until.map(ModelsInfo.At.lift.carried(_))
        )
  }

object QuotaGuardControllers:
  def unavailable(tokens: RunTokens, authorizer: Authorizer): Gated[QuotaGuardInfo, QuotaGuardInfo.Reply]^ =
    new Gated[QuotaGuardInfo, QuotaGuardInfo.Reply]:
      def answer(
          input: QuotaGuardInfo,
          authorization: Option[Gated.Authorization],
          human: => Either[Problems, Principal]
      ): Either[Problems, QuotaGuardInfo.Reply] =
        admitted(tokens, authorizer, authorization, human)(
          Left(util.nonempty.NonEmptyVector.one(Spending.Problem.Unconfigured))
        )

  private def admitted[A](
      tokens: RunTokens,
      authorizer: Authorizer,
      authorization: Option[Gated.Authorization],
      human: => Either[Problems, Principal]
  )(work: => Either[Problems, A]): Either[Problems, A] =
    authorization.flatMap(value => RunToken.Text.presented(Header.Value.lift.carried(value))) match
      case Some(token) => tokens.admitted(RunToken.Offered.bearer(token), RunToken.Path.Shared).flatMap(_ => work)
      case None        => human.flatMap(principal => authorizer.lend(Grant.SettingsWrite, principal)(work).flatten)

  private type Text = Text.T
  private object Text extends Newtype[String, Pure]:
    private[QuotaGuardControllers] def of(text: String): Text = carry(text)
