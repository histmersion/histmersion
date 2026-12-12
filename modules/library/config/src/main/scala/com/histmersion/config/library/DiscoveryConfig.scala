package com.histmersion.config.library

import com.histmersion.domain.kernel.time.Year
import com.histmersion.domain.library.acquisition.{Assessment, Discovery, Scholarly, Work}
import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.config.NewtypeConfig.given
import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import io.github.iltotore.iron.constraint.any.Pure
import io.github.iltotore.iron.constraint.numeric.{GreaterEqual, LessEqual}
import org.ekrich.config.Config

final case class DiscoveryConfig(
    searchLimit: DiscoveryConfig.Count,
    minYear: Year,
    followupsLimit: DiscoveryConfig.Count,
    wellCitedAt: DiscoveryConfig.Count,
    lowCitedAt: DiscoveryConfig.Count,
    staleBefore: Year
) derives ConfigReader:
  def discovery(largest: DiscoveryConfig.Count): Discovery.Settings = Discovery.Settings(
    since = minYear,
    searchLimit = Scholarly.Limit.lift.carried(searchLimit),
    followupsLimit = Scholarly.Limit.lift.carried(followupsLimit),
    largest = Scholarly.Limit.lift.carried(largest),
    assessment = Assessment.Settings(
      wellCited = Work.Count.lift.carried(wellCitedAt),
      lowCited = Work.Count.lift.carried(lowCitedAt),
      staleBefore = staleBefore
    )
  )

object DiscoveryConfig:
  type Count = Count.T
  object Count extends Newtype[Int, GreaterEqual[1] & LessEqual[2147483647]]

  type Address = Address.T
  object Address extends Newtype[String, Pure]

  final case class Upstream(url: Address) derives ConfigReader

  final case class Mirror(csvUrl: Address) derives ConfigReader

  def settings(root: Config): Either[ConfigDecodingError, Discovery.Settings] =
    for
      defaults <- ConfigReader[DiscoveryConfig].from(root.getValue("histmersion.acquire.defaults"))
      largest <- ConfigReader[Count].from(root.getValue("histmersion.limits.max-page"))
    yield defaults.discovery(largest)

  def scholarly(root: Config): Either[ConfigDecodingError, Scholarly.Settings] =
    def service(path: String): Either[ConfigDecodingError, Scholarly.Address] =
      ConfigReader[Upstream].from(root.getValue(path)).map(found => Scholarly.Address.lift.carried(found.url))
    for
      openalex <- service("histmersion.acquire.openalex")
      crossref <- service("histmersion.acquire.crossref")
      unpaywall <- service("histmersion.acquire.unpaywall")
      semantic <- service("histmersion.acquire.semantic-scholar")
      wikipedia <- service("histmersion.acquire.wikipedia")
      mirror <- ConfigReader[Mirror].from(root.getValue("histmersion.acquire.retraction-watch"))
      contact <- ConfigReader[Address].from(root.getValue("histmersion.acquire.contact-email"))
    yield Scholarly.Settings(
      openalex = openalex,
      crossref = crossref,
      unpaywall = unpaywall,
      semantic = semantic,
      wikipedia = wikipedia,
      retractions = Scholarly.Address.lift.carried(mirror.csvUrl),
      contact = Scholarly.Contact.present(Scholarly.Contact.lift.carried(contact))
    )
