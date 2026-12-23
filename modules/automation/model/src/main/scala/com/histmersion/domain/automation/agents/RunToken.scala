package com.histmersion
package domain.automation.agents

import domain.automation.subjects.AgentRun
import domain.kernel.entity.Id
import domain.kernel.problem.{Outcome, Problem, Problems}
import kernel.{Newtype, Secret}
import util.http.Header
import util.jobs.RunJobs

import io.github.iltotore.iron.constraint.any.Pure

import java.time.{Duration, Instant}

final class RunToken private[agents] (
    private[agents] val text: Secret[RunToken.Text],
    val definition: AgentDefinition.Name,
    val step: AgentRun.Step,
    val reads: Set[AgentTool.Contribution.Read],
    val tools: RunToken.Tools,
    val expires: RunToken.Expiry,
    authority: RunToken.Authority
):
  private[agents] def live(now: Instant): Boolean = RunToken.Expiry.after(expires, now)

  private[agents] def authorized: Either[Problems, Set[AgentTool.Contribution.Read]] = authority.admitted(reads)

  private[agents] def publishing[A](work: => Either[Problems, A]): Either[Problems, A] =
    authority.publishing(reads)(work)

  private[agents] def proves(offered: RunToken.Offered): Boolean =
    text.verifies(offered.text)(RunToken.Text.same)

  override def toString: String = s"RunToken($definition, ${step.run})"

object RunToken:
  enum Tools derives CanEqual:
    case Definition
    case Offered(names: Vector[ToolName])

  trait Authority:
    def admitted(reads: Set[AgentTool.Contribution.Read]): Either[Problems, Set[AgentTool.Contribution.Read]]

    def publishing[A](reads: Set[AgentTool.Contribution.Read])(work: => Either[Problems, A]): Either[Problems, A] =
      admitted(reads).flatMap(_ => work)

  object Authority:
    def unrestricted: Authority = new Authority:
      def admitted(reads: Set[AgentTool.Contribution.Read]): Either[Problems, Set[AgentTool.Contribution.Read]] =
        Right(reads)

  trait Revocation:
    def revoked(run: Id[RunJobs.Row]): Unit

  type Text = Text.T
  object Text extends Newtype[String, Pure]:
    private[agents] def drawn(written: String): Text = carry(written)
    def presented(authorization: Header.Value): Option[Text] =
      val written = unwrap(lift.carried(authorization))
      Option
        .when(written.startsWith(bearerScheme))(written.stripPrefix(bearerScheme).trim)
        .filter(token => token.startsWith(RunTokens.prefix) && token.length > RunTokens.prefix.length)
        .map(carry)

    private def bearerScheme = "Bearer "

    private[RunToken] def same(issued: Text, presented: Text): Boolean =
      val (expected, offered) = (unwrap(issued), unwrap(presented))
      expected.length == offered.length &&
      expected.indices.foldLeft(0)((difference, at) => difference | (expected(at) ^ offered(at))) == 0

  final class Offered private (private[agents] val text: Text):
    override def toString: String = "RunToken.Offered(hidden)"

  object Offered:
    def bearer(text: Text): Offered = Offered(text)

  type Lifetime = Lifetime.T
  object Lifetime extends Newtype[Duration, Pure]:
    def of(duration: Duration): Lifetime = carry(duration)

    private[agents] def bounded(lifetime: Lifetime): Duration =
      val asked = unwrap(lifetime)
      if asked.compareTo(Duration.ofSeconds(1)) < 0 then Duration.ofSeconds(1) else asked

  type Grace = Grace.T
  object Grace extends Newtype[Duration, Pure]:
    def of(duration: Duration): Grace = carry(duration)
    extension (grace: Grace) def after(limit: Duration): Lifetime = Lifetime.of(limit.plus(unwrap(grace)))

  type Expiry = Expiry.T
  object Expiry extends Newtype[Instant, Pure]:
    private[agents] def of(now: Instant, lifetime: Lifetime): Expiry = carry(now.plus(Lifetime.bounded(lifetime)))
    private[agents] def after(expiry: Expiry, now: Instant): Boolean = unwrap(expiry).isAfter(now)

  enum Path derives CanEqual:
    case Shared
    case Agent(name: AgentDefinition.Name)

  final case class Admission(
      definition: AgentDefinition.Name,
      step: AgentRun.Step,
      reads: Set[AgentTool.Contribution.Read],
      tools: Tools = Tools.Definition
  ) derives CanEqual

  enum Refused extends Problem derives CanEqual:
    case Unauthenticated
    case OtherAgent(holder: AgentDefinition.Name, asked: AgentDefinition.Name)

    def outcome: Outcome = Outcome.Refused
