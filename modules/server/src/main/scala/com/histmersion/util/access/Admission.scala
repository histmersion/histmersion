package com.histmersion
package util.access

import java.net.InetAddress
import java.nio.charset.StandardCharsets.UTF_8
import java.security.MessageDigest

import scala.jdk.CollectionConverters.*

import io.github.iltotore.iron.constraint.any.Pure

import com.histmersion.api.WebPaths
import com.histmersion.config.AuthConfig
import com.histmersion.util.problem.Problem
import com.histmersion.lint.{tolerated, LintRule}

enum Admission(val wire: String) derives CanEqual:
  case Trusted extends Admission("trusted")

  case KeyHolder extends Admission("key")

  case RunToken extends Admission("run-token")

  case Agent extends Admission("agent")

  case Public extends Admission("public")

object Admission:
  val Header = "X-Histmersion-Admission"

  final case class Request(
      peer: InetAddress,
      port: AccessPolicy.Port,
      method: Method,
      path: Path,
      host: Option[HeaderText],
      origin: Option[HeaderText],
      referer: Option[HeaderText],
      forwarding: Forwarding,
      presented: Presented
  )

  enum Method derives CanEqual:
    case Read

    case Change

    case Other

  object Method:
    def of(name: String): Method = name.toUpperCase(java.util.Locale.ROOT) match
      case "GET" | "HEAD"                      => Read
      case "POST" | "PUT" | "PATCH" | "DELETE" => Change
      case _                                   => Other

  type Path = Path.T
  object Path extends Newtype[String, Pure]:
    def ofTarget(uri: String): Path = Path(uri.takeWhile(c => c != '?' && c != '#'))

  type HeaderText = HeaderText.T
  object HeaderText extends Newtype[String, Pure]:
    def all(values: java.util.List[String]): List[HeaderText] = values.asScala.toList.map(HeaderText(_))

    def joined(values: List[HeaderText]): String = values.map(_.value).mkString(",")

  private enum Standing derives CanEqual:
    case Unlisted, Refused, UndeclaredProxy, Trusted, NeedsKey

  private object Standing:
    def of(requirement: Option[AccessPolicy.Requirement]): Standing = requirement match
      case None                                         => Unlisted
      case Some(AccessPolicy.Requirement.Refused)       => Refused
      case Some(AccessPolicy.Requirement.Trusted)       => Trusted
      case Some(AccessPolicy.Requirement.Authenticated) => NeedsKey

  enum Presented derives CanEqual:
    case Absent, ApiKey, RunToken, Wrong

  type Bearer = Bearer.T
  object Bearer extends Newtype[String, Pure]:
    def of(header: String): Option[Bearer] =
      Option(header).map(_.trim).filter(_.startsWith("Bearer ")).map(h => Bearer(h.drop("Bearer ".length).trim))

    extension (b: Bearer)
      @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
      def matches(key: AuthConfig.ApiKey): Boolean =
        val expected = s"$key"
        expected.nonEmpty && MessageDigest.isEqual(sha256(s"$b"), sha256(expected))

    private def sha256(text: String): Array[Byte] = MessageDigest.getInstance("SHA-256").digest(text.getBytes(UTF_8))

  final case class AgentPaths(mcp: Path, quota: Path)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def isPublic(method: Method, path: Path): Boolean =
    method == Method.Read && {
      val p = s"$path"
      p == "/api/health" || p == "/api/version" || p.startsWith("/web/") ||
      WebPaths.isApp(p.split('/').toList.filter(_.nonEmpty).map(WebPaths.Segment(_)))
    }

  def decide(request: Request, policy: AccessPolicy, agent: AgentPaths): Either[Problem, Admission] =
    standingOf(request, policy) match
      case Standing.Unlisted        => Left(Problem.Refused.Policy(Problem.Refused.Rule.NetworkNotAccepted))
      case Standing.Refused         => Left(Problem.Refused.Policy(Problem.Refused.Rule.NetworkRefused))
      case Standing.UndeclaredProxy => Left(Problem.Refused.Policy(Problem.Refused.Rule.UndeclaredProxy))
      case admitted @ (Standing.Trusted | Standing.NeedsKey) => accepted(request, policy, agent, admitted)

  private def standingOf(request: Request, policy: AccessPolicy): Standing =
    policy.requirementOf(request.peer) match
      case None                                   => Standing.Unlisted
      case Some(AccessPolicy.Requirement.Refused) => Standing.Refused
      case peer @ Some(_)                         =>
        ClientAddress.of(request.peer, request.forwarding, policy) match
          case ClientAddress.Undeclared        => Standing.UndeclaredProxy
          case ClientAddress.Direct(_)         => Standing.of(peer)
          case ClientAddress.Forwarded(client) => Standing.of(policy.requirementOf(client))
          case ClientAddress.Unusable(_)       => Standing.NeedsKey

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def accepted(
      request: Request,
      policy: AccessPolicy,
      agent: AgentPaths,
      standing: Standing
  ): Either[Problem, Admission] =
    val host = request.host.map(h => AccessPolicy.HostName.ofHeader(s"$h"))
    if !host.exists(policy.answersTo) then Left(Problem.Refused.Misdirected(Problem.Raw(host.fold("")(h => s"$h"))))
    else if request.method == Method.Change && !sameSite(request, policy) then
      Left(Problem.Refused.Policy(Problem.Refused.Rule.CrossSite))
    else if s"${request.path}" == s"${agent.mcp}" || s"${request.path}".startsWith(s"${agent.mcp}/") then Right(Agent)
    else if standing == Standing.Trusted then Right(Trusted)
    else
      request.presented match
        case Presented.ApiKey                                  => Right(KeyHolder)
        case Presented.RunToken if request.path == agent.quota => Right(RunToken)
        case _ if isPublic(request.method, request.path)       => Right(Public)
        case _ => Left(Problem.Refused.Unauthenticated(Problem.Refused.Credential.ApiKey))

  /** A change's page is the server's own when its `Origin` (or, without one, its `Referer`) is an accepted origin. A
    * request with neither is no browser page's (the CLI, an MCP client) and carries no cookie a page could ride on, so
    * it passes; an origin that does not parse (`null`, from a sandboxed frame or a file) does not.
    */
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def sameSite(request: Request, policy: AccessPolicy): Boolean =
    request.origin.orElse(request.referer) match
      case None       => true
      case Some(text) =>
        AccessPolicy.Origin.parse(s"$text").exists(policy.acceptsChangesFrom(_, request.port))
