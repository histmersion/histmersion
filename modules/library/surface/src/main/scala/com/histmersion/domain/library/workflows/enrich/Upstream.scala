package com.histmersion
package domain.library.workflows.enrich

import domain.automation.agents.RunService
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.library.acquisition.{Assessment, Deposited, Discovery, Work}
import domain.library.workflows.{EnrichmentCheck, EnrichSource}
import operations.grant.{Authorizer, Grant}
import util.runtime.Live

final class Upstream(
    discovery: Discovery,
    authorizer: Authorizer,
    settings: Live[EnrichSource.Settings]
) extends EnrichSource.Upstream:
  def metadata(record: RunService.Record, loaded: EnrichSource.Loaded): EnrichSource.Read[Work] =
    doi(loaded) match
      case Left(why)  => EnrichSource.Read.Skipped(why)
      case Right(doi) => taken(record)(discovery.meta(Work.Written.lift.carried(doi)).map(_.work))

  def references(record: RunService.Record, loaded: EnrichSource.Loaded): EnrichSource.Read[Deposited.Listed] =
    doi(loaded) match
      case Left(why)  => EnrichSource.Read.Skipped(why)
      case Right(doi) => taken(record)(discovery.deposited(Work.Written.lift.carried(doi)))

  def assess(record: RunService.Record, loaded: EnrichSource.Loaded): EnrichSource.Read[Assessment] =
    doi(loaded) match
      case Left(why) => EnrichSource.Read.Skipped(why)
      case Right(_)  => taken(record)(discovery.checked(Work.Written.lift.carried(loaded.citekey)))

  private def doi(loaded: EnrichSource.Loaded): Either[EnrichmentCheck.Text, Work.Doi] =
    if settings.current.upstream == EnrichSource.Network.Disabled then
      Left(EnrichmentCheck.Text("agents.enrich.upstream is off"))
    else loaded.doi.toRight(EnrichmentCheck.Text("the source has no DOI"))

  private def taken[A](record: RunService.Record)(
      work: Granted.LibraryRead ?=> Either[Problems, A]
  ): EnrichSource.Read[A] =
    authorizer
      .lend(Grant.LibraryRead, record.row.starter.getOrElse(Principal.Anonymous))(work)
      .flatten
      .fold(EnrichSource.Read.Failed(_), EnrichSource.Read.Found(_))
