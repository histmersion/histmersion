package com.histmersion
package config.library

import domain.library.acquisition.{Candidate, Scholarly, Searching, Sweeping}
import kernel.Newtype
import kernel.boundary.config.NewtypeConfig.given

import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import io.github.iltotore.iron.constraint.any.Pure
import io.github.iltotore.iron.constraint.numeric.{GreaterEqual, LessEqual}
import org.ekrich.config.Config

final case class CandidateSweepConfig(
    indexes: Vector[CandidateSweepConfig.Index],
    lookbackDays: CandidateSweepConfig.Count,
    perWatch: CandidateSweepConfig.Limit,
    sources: CandidateSweepConfig.Count,
    authorsPerSource: CandidateSweepConfig.Count,
    storedAuthors: CandidateSweepConfig.Count,
    abstractChars: CandidateSweepConfig.Count,
    arxivApiUrl: DiscoveryConfig.Address
) derives ConfigReader:
  def settings: Sweeping.Settings = Sweeping.Settings(
    indexes.map(Candidate.Index.lift.carried(_)),
    Sweeping.Lookback.lift.carried(lookbackDays),
    Searching.Limit.lift.carried(perWatch),
    sources = Sweeping.Most.lift.carried(sources),
    authors = Sweeping.Most.lift.carried(authorsPerSource),
    storedAuthors = Sweeping.Most.lift.carried(storedAuthors),
    abstractChars = Candidate.Abstract.Chars.lift.carried(abstractChars)
  )

object CandidateSweepConfig:
  type Index = Index.T
  object Index extends Newtype[String, Pure]
  type Count = Count.T
  object Count extends Newtype[Int, GreaterEqual[0] & LessEqual[2147483647]]
  type Limit = Limit.T
  object Limit extends Newtype[Int, GreaterEqual[1] & LessEqual[100]]
  def read(root: Config): Either[ConfigDecodingError, CandidateSweepConfig] =
    ConfigReader[CandidateSweepConfig].from(root.getValue("histmersion.acquire.candidates"))

  def addresses(root: Config): Either[ConfigDecodingError, Searching.Addresses] =
    for
      candidates <- read(root)
      europepmc <- ConfigReader[DiscoveryConfig.Upstream].from(root.getValue("histmersion.acquire.europepmc"))
      core <- ConfigReader[DiscoveryConfig.Upstream].from(root.getValue("histmersion.acquire.core"))
    yield Searching.Addresses(
      europepmc = Scholarly.Address.lift.carried(europepmc.url),
      arxiv = Scholarly.Address.lift.carried(candidates.arxivApiUrl),
      core = Scholarly.Address.lift.carried(core.url)
    )
