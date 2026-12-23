package com.histmersion
package domain.automation.agents

import domain.automation.subjects.AgentRun
import domain.kernel.entity.Id
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import kernel.{Newtype, Secret}
import kernel.boundary.text.Show.shown
import operations.grant.Authorizer
import util.jobs.RunJobs
import util.runtime.Live

import io.github.iltotore.iron.constraint.any.Pure

import java.time.Duration

final class StepTokens(tokens: RunTokens, authorizer: Authorizer, grace: Live[RunToken.Grace])
    extends RunToken.Revocation:
  def this(tokens: RunTokens, authorizer: Authorizer, grace: RunToken.Grace) =
    this(tokens, authorizer, Live.fixed(grace))

  def revoked(run: Id[RunJobs.Row]): Unit = tokens.revoked(StepTokens.run(run))

  def lending[A](
      starter: Principal,
      definition: AgentDefinition.Name,
      step: AgentRun.Step,
      limit: Duration
  )(work: Secret[RunToken.Text] => A): A =
    scoped(starter, definition, step, limit, RunToken.Authority.unrestricted, RunToken.Tools.Definition)(work)

  def scoped[A](
      starter: Principal,
      definition: AgentDefinition.Name,
      step: AgentRun.Step,
      limit: Duration,
      authority: RunToken.Authority,
      tools: RunToken.Tools
  )(work: Secret[RunToken.Text] => A): A =
    val current = new RunToken.Authority:
      def admitted(reads: Set[AgentTool.Contribution.Read]): Either[Problems, Set[AgentTool.Contribution.Read]] =
        authority.admitted(reads).map(_.intersect(LentTools.readable(authorizer, starter)))

      override def publishing[B](reads: Set[AgentTool.Contribution.Read])(
          publish: => Either[Problems, B]
      ): Either[Problems, B] =
        authority.publishing(reads.intersect(LentTools.readable(authorizer, starter)))(publish)
    val token = tokens.scoped(
      definition,
      step,
      LentTools.readable(authorizer, starter),
      grace.current.after(limit),
      current,
      tools
    )
    try work(token)
    finally tokens.revoked(step)

object StepTokens:
  def run(id: Id[RunJobs.Row]): AgentRun.Id = AgentRun.Id.lift.carried(Identity.of(id.shown))

  private object Identity extends Newtype[String, Pure]:
    private[StepTokens] def of(text: String): T = carry(text)
