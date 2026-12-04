package com.histmersion
package upstreams.landing

import io.github.iltotore.iron.constraint.any.Pure

import java.util.Locale
import java.util.regex.Pattern
import scala.util.matching.Regex

final case class InvenioRecord(repository: InvenioRecord.Repository, id: InvenioRecord.Id):
  def filesUrl: RepositoryLanding.Candidate.Url =
    RepositoryLanding.Candidate.Url(s"${repository.host.origin}${id.filesPath}")

object InvenioRecord:
  type Id = Id.T
  object Id extends Newtype[String, Pure]:
    extension (id: Id) def filesPath: String = s"/api/records/${id.value}/files"

  type Locator = Locator.T
  object Locator extends Newtype[String, Pure]:
    extension (locator: Locator)
      def recordId(patterns: List[Regex]): Option[String] =
        patterns.iterator
          .flatMap(_.findFirstMatchIn(locator.value.trim))
          .map(_.group(1).toLowerCase(Locale.ROOT))
          .nextOption()

  final case class Repository(host: Repository.Host, doiPrefix: Repository.DoiPrefix):
    def patterns: List[Regex] = List(host.recordUrl, doiPrefix.doi)

  object Repository:
    private val RecordId = "([a-z0-9]+(?:-[a-z0-9]+)+)"

    type Host = Host.T
    object Host extends Newtype[String, Pure]:
      extension (host: Host)
        def origin: String = s"https://${host.value}"
        def recordUrl: Regex =
          s"(?i)^https?://(?:www\\.)?${Pattern.quote(host.value)}(?:/(?:records|api/records)/|:)$RecordId(?=$$|[/?#])".r

    type DoiPrefix = DoiPrefix.T
    object DoiPrefix extends Newtype[String, Pure]:
      extension (prefix: DoiPrefix)
        def doi: Regex =
          s"(?i)(?:^|doi\\.org/)${Pattern.quote(prefix.value)}/$RecordId$$".r

  def of(locator: Locator, repositories: List[Repository]): Option[InvenioRecord] =
    repositories.iterator
      .flatMap(r => locator.recordId(r.patterns).map(id => InvenioRecord(r, Id(s"$id"))))
      .nextOption()
